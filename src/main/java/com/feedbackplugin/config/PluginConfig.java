package com.feedbackplugin.config;

import com.feedbackplugin.FeedbackPlugin;
import com.feedbackplugin.util.MessageUtil;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * 插件配置管理器：负责 config.yml / messages.yml 的加载、保存与 GUI 配置项读写。
 * 所有字段在主线程（插件启用阶段）加载；运行时的读取均为只读，写入统一通过 GUI 在玩家所在区域线程执行。
 */
public final class PluginConfig {

    private final FeedbackPlugin plugin;
    /** volatile 保证 reload 替换引用后其他区域线程能立即看到新对象 */
    private volatile FileConfiguration config;
    private volatile FileConfiguration messages;
    private final File configFile;
    private final File messagesFile;
    /** 配置写盘合并：标记是否有未落盘的改动 */
    private final java.util.concurrent.atomic.AtomicBoolean configDirty =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private final java.util.concurrent.atomic.AtomicBoolean configWriteScheduled =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    public PluginConfig(FeedbackPlugin plugin) {
        this.plugin = plugin;
        this.configFile = new File(plugin.getDataFolder(), "config.yml");
        this.messagesFile = new File(plugin.getDataFolder(), "messages.yml");
    }

    /** 加载或重新加载配置与消息文件 */
    public void reload() {
        if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
            plugin.getLogger().warning("无法创建插件数据文件夹");
        }
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        this.config = plugin.getConfig();

        if (!messagesFile.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        this.messages = YamlConfiguration.loadConfiguration(messagesFile);
        // 将内置消息文件中的新增项补齐到用户文件（保留用户自定义值）
        try (java.io.InputStream in = plugin.getResource("messages.yml")) {
            if (in != null) {
                YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                        new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
                this.messages.setDefaults(defaults);
                this.messages.options().copyDefaults(true);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "读取默认消息文件失败", e);
        }

        plugin.getLogger().info("配置已加载（前缀：" + getPrefix() + "）");
    }

    /** 保存主配置文件 */
    public boolean saveConfig() {
        try {
            config.save(configFile);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "保存 config.yml 失败", e);
            return false;
        }
    }

    /** 保存消息配置文件 */
    public boolean saveMessages() {
        if (messages == null) {
            return false;
        }
        try {
            messages.save(messagesFile);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "保存 messages.yml 失败", e);
            return false;
        }
    }

    // ==================== 配置项读取 ====================

    public String getPrefix() {
        return config.getString("prefix", "§8[§b反馈§8] §r");
    }

    public boolean isDebug() {
        return config.getBoolean("debug", false);
    }

    public int getCooldownSeconds() {
        return Math.max(0, config.getInt("cooldown-seconds", 15));
    }

    public int getMaxContentLength() {
        return Math.max(1, config.getInt("max-content-length", 500));
    }

    public boolean isAllowCustomInput() {
        return config.getBoolean("allow-custom-input", true);
    }

    public boolean isNotifyAdminOnSubmit() {
        return config.getBoolean("notify-admin-on-submit", true);
    }

    public boolean isNotifyPlayerOnSubmit() {
        return config.getBoolean("notify-player-on-submit", true);
    }

    public int getMaxFeedbacks() {
        return Math.max(0, config.getInt("max-feedbacks", 1000));
    }

    public String getTitle(String key) {
        return config.getString("gui-titles." + key, "§b反馈插件");
    }

    public String getButton(String key) {
        return config.getString("gui-buttons." + key, "§7按钮");
    }

    /**
     * 读取预设反馈项列表。
     * 返回每个元素的 Map：name, description, material, enabled。
     */
    public List<Map<String, Object>> getPresetCategories() {
        List<Map<String, Object>> result = new ArrayList<>();
        List<?> raw = config.getList("preset-categories");
        if (raw == null) {
            return result;
        }
        for (Object obj : raw) {
            if (obj instanceof Map<?, ?> map) {
                Map<String, Object> item = new LinkedHashMap<>();
                Object nameVal = map.get("name");
                Object descVal = map.get("description");
                Object matVal = map.get("material");
                Object enabledVal = map.get("enabled");
                item.put("name", nameVal == null ? "未命名" : String.valueOf(nameVal));
                item.put("description", descVal == null ? "" : String.valueOf(descVal));
                String materialName = matVal == null ? "BOOK" : String.valueOf(matVal);
                Material material = Material.matchMaterial(materialName);
                item.put("material", material != null ? material : Material.BOOK);
                item.put("enabled", enabledVal == null || Boolean.parseBoolean(String.valueOf(enabledVal)));
                result.add(item);
            }
        }
        return result;
    }

    /**
     * 设置配置项（供 GUI 调用），value 支持基本类型。
     * 磁盘写入异步合并执行，避免在 Folia 区域线程同步 I/O 造成卡顿。
     */
    public void setConfigValue(String path, Object value) {
        config.set(path, value);
        configDirty.set(true);
        scheduleConfigSave();
    }

    /** 安排异步合并写盘（单飞：短时间内多次修改合并为一次写入） */
    private void scheduleConfigSave() {
        if (!configDirty.get() || plugin.isDisabling()) {
            return;
        }
        if (!configWriteScheduled.compareAndSet(false, true)) {
            return;
        }
        plugin.getServer().getAsyncScheduler().runDelayed(plugin,
                task -> flushConfig(), 200L, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    /** 真正写盘（异步线程），写入期间新的改动会在 finally 补安排 */
    private void flushConfig() {
        try {
            synchronized (this) {
                saveConfig();
                configDirty.set(false);
            }
        } finally {
            configWriteScheduled.set(false);
            if (configDirty.get() && !plugin.isDisabling()) {
                scheduleConfigSave();
            }
        }
    }

    /** 插件关闭时同步落盘所有未保存的配置改动 */
    public void shutdownSave() {
        if (configDirty.get()) {
            saveConfig();
            configDirty.set(false);
        }
    }

    /** 获取配置文件的底层对象（仅供 GUI 高级编辑使用） */
    public FileConfiguration getConfig() {
        return config;
    }

    /** 获取消息配置文件 */
    public FileConfiguration getMessages() {
        return messages;
    }

    // ==================== 消息读取 ====================

    public String msg(String path, String... replacements) {
        String raw = messages.getString("messages." + path, "");
        String prefix = getPrefix();
        String result = MessageUtil.replace(raw, replacements);
        return result.replace("{prefix}", prefix);
    }

    public List<String> msgList(String path) {
        List<String> raw = messages.getStringList("messages." + path);
        List<String> result = new ArrayList<>();
        for (String line : raw) {
            result.add(line.replace("{prefix}", getPrefix()));
        }
        return result;
    }

    /** 获取消息文件对象（供 GUI 编辑消息） */
    public FileConfiguration getMessageFile() {
        return messages;
    }
}
