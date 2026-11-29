package com.feedbackplugin.data;

import com.feedbackplugin.FeedbackPlugin;
import com.feedbackplugin.config.PluginConfig;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * 反馈数据存储管理器。
 * 核心数据使用 ConcurrentHashMap + 原子序号保证 Folia 多线程环境下的线程安全；
 * 对"新增 + 数量限制"等复合操作额外用同步锁保护，避免并发超限或误删；
 * 磁盘写入通过异步调度器执行，不阻塞区域线程；采用"临时文件 + 原子移动"防止崩溃写坏数据；
 * 同一时刻只允许一个写任务（单飞），关闭阶段不再安排新任务。
 */
public final class FeedbackStorage {

    private final FeedbackPlugin plugin;
    private final PluginConfig config;
    private final ConcurrentMap<Integer, FeedbackEntry> entries = new ConcurrentHashMap<>();
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final File dataFile;
    /** 不可变、线程安全的日期格式化器（替代 SimpleDateFormat，消除同步开销） */
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                    .withZone(ZoneId.systemDefault());
    private volatile boolean dirty = false;
    private volatile long lastSave = 0L;
    /** 保证同一时刻只有一个异步写任务被安排（单飞），避免并发写坏文件 */
    private final AtomicBoolean writeScheduled = new AtomicBoolean(false);
    /** 插件关闭标志：关闭后不再安排新的异步写任务 */
    private volatile boolean closing = false;

    public FeedbackStorage(FeedbackPlugin plugin, PluginConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.dataFile = new File(plugin.getDataFolder(), "feedbacks.yml");
    }

    /** 加载反馈数据到内存 */
    public void load() {
        entries.clear();
        if (!dataFile.exists()) {
            return;
        }
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(dataFile);
            ConfigurationSection section = yaml.getConfigurationSection("feedbacks");
            if (section == null) {
                return;
            }
            int maxId = 0;
            for (String key : section.getKeys(false)) {
                try {
                    int id = Integer.parseInt(key);
                    ConfigurationSection e = section.getConfigurationSection(key);
                    if (e == null) {
                        continue;
                    }
                    UUID uuid;
                    try {
                        uuid = UUID.fromString(e.getString("uuid", ""));
                    } catch (IllegalArgumentException ex) {
                        uuid = new UUID(0L, 0L);
                    }
                    FeedbackEntry entry = new FeedbackEntry(
                            id,
                            uuid,
                            e.getString("player", "未知"),
                            e.getString("category", "其他"),
                            e.getString("content", ""),
                            e.getLong("time", System.currentTimeMillis()),
                            e.getBoolean("read", false)
                    );
                    entries.put(id, entry);
                    maxId = Math.max(maxId, id);
                } catch (Exception ex) {
                    plugin.getLogger().log(Level.WARNING, "跳过损坏的反馈记录：" + key, ex);
                }
            }
            nextId.set(maxId + 1);
            plugin.getLogger().info("已加载 " + entries.size() + " 条反馈数据");
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "加载反馈数据失败", e);
        }
    }

    /**
     * 新增一条反馈，返回生成的反馈编号。
     * 线程安全：使用原子自增编号，ConcurrentHashMap 写入；
     * "放入 + 数量限制"在锁内完成，避免并发下超限或误删。
     */
    public int add(UUID uuid, String playerName, String category, String content) {
        int id = nextId.getAndIncrement();
        FeedbackEntry entry = new FeedbackEntry(id, uuid, playerName, category, content,
                System.currentTimeMillis(), false);
        synchronized (this) {
            entries.put(id, entry);
            dirty = true;
            enforceLimit();
        }
        scheduleSave();
        return id;
    }

    /** 删除指定反馈 */
    public boolean delete(int id) {
        FeedbackEntry removed = entries.remove(id);
        if (removed != null) {
            dirty = true;
            scheduleSave();
            return true;
        }
        return false;
    }

    /** 标记反馈为已读 */
    public boolean markRead(int id) {
        FeedbackEntry entry = entries.get(id);
        if (entry == null) {
            return false;
        }
        entry.setRead(true);
        dirty = true;
        scheduleSave();
        return true;
    }

    /** 获取指定反馈 */
    public FeedbackEntry get(int id) {
        return entries.get(id);
    }

    /** 获取所有反馈，按编号倒序（最新的在前），返回不可变副本 */
    public List<FeedbackEntry> getAll() {
        List<FeedbackEntry> list = new ArrayList<>(entries.values());
        list.sort(Comparator.comparingInt(FeedbackEntry::getId).reversed());
        return Collections.unmodifiableList(list);
    }

    /** 获取指定玩家的反馈，按编号倒序 */
    public List<FeedbackEntry> getByPlayer(UUID uuid) {
        List<FeedbackEntry> list = new ArrayList<>();
        for (FeedbackEntry entry : entries.values()) {
            if (entry.getPlayerUuid().equals(uuid)) {
                list.add(entry);
            }
        }
        list.sort(Comparator.comparingInt(FeedbackEntry::getId).reversed());
        return Collections.unmodifiableList(list);
    }

    /** 统计信息 */
    public int size() {
        return entries.size();
    }

    public int unreadCount() {
        int count = 0;
        for (FeedbackEntry entry : entries.values()) {
            if (!entry.isRead()) {
                count++;
            }
        }
        return count;
    }

    /** 清空所有反馈 */
    public void clear() {
        synchronized (this) {
            entries.clear();
            nextId.set(1);
            dirty = true;
        }
        scheduleSave();
    }

    /** 应用最大条数限制，删除最早的反馈（调用方持有 this 锁） */
    private void enforceLimit() {
        int limit = config.getMaxFeedbacks();
        if (limit <= 0 || entries.size() <= limit) {
            return;
        }
        // 收集所有 id 排序后按最旧顺序删除，避免在遍历 keySet 的同时修改
        List<Integer> ids = new ArrayList<>(entries.keySet());
        ids.sort(Integer::compareTo);
        for (int i = 0; i < ids.size() - limit && i < ids.size(); i++) {
            entries.remove(ids.get(i));
        }
    }

    /** 格式化时间戳（线程安全，无锁） */
    public String formatTime(long timestamp) {
        return DATE_FORMAT.format(Instant.ofEpochMilli(timestamp));
    }

    /**
     * 安排异步保存：将磁盘写操作交给 AsyncScheduler，
     * 在 Folia 与 Paper 上均不阻塞区域线程。
     */
    public void scheduleSave() {
        if (closing || !dirty) {
            return;
        }
        // 单飞：如果已有写任务在等待或执行，仅保留 dirty 标记，由该任务负责写入
        if (!writeScheduled.compareAndSet(false, true)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastSave < 500L) {
            plugin.getServer().getAsyncScheduler().runDelayed(plugin,
                    task -> saveNow(), 1L, TimeUnit.SECONDS);
        } else {
            plugin.getServer().getAsyncScheduler().runNow(plugin, task -> saveNow());
        }
    }

    /** 立即保存（在异步线程执行），使用 synchronized 保证文件写入串行化 */
    private void saveNow() {
        try {
            synchronized (this) {
                lastSave = System.currentTimeMillis();
                if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
                    return;
                }
                YamlConfiguration yaml = new YamlConfiguration();
                for (FeedbackEntry entry : entries.values()) {
                    String path = "feedbacks." + entry.getId();
                    yaml.set(path + ".uuid", entry.getPlayerUuid().toString());
                    yaml.set(path + ".player", entry.getPlayerName());
                    yaml.set(path + ".category", entry.getCategory());
                    yaml.set(path + ".content", entry.getContent());
                    yaml.set(path + ".time", entry.getTimestamp());
                    yaml.set(path + ".read", entry.isRead());
                }
                atomicSave(yaml);
                dirty = false;
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "保存反馈数据失败", e);
            dirty = true;
        } finally {
            writeScheduled.set(false);
            // 写入期间若又有新数据到达且仍在运行，补安排一次写；关闭阶段不再安排
            if (dirty && !closing) {
                scheduleSave();
            }
        }
    }

    /**
     * 原子写入：先写临时文件，再通过 ATOMIC_MOVE 替换目标文件。
     * 若文件系统不支持原子移动则退化为普通 REPLACE_EXISTING 移动。
     */
    private void atomicSave(YamlConfiguration yaml) throws IOException {
        Path target = dataFile.toPath();
        Path tmp = target.resolveSibling(dataFile.getName() + ".tmp");
        yaml.save(tmp.toFile());
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * 插件关闭时强制同步保存（避免数据丢失）。
     * 设置 closing 标志阻止任何新的异步任务安排，然后同步写盘。
     */
    public void shutdownSave() {
        closing = true;
        saveNow();
    }
}
