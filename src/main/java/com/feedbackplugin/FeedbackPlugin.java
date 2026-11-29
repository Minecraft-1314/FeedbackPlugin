package com.feedbackplugin;

import com.feedbackplugin.command.FeedbackCommand;
import com.feedbackplugin.command.FeedbackAdminCommand;
import com.feedbackplugin.config.PluginConfig;
import com.feedbackplugin.data.FeedbackStorage;
import com.feedbackplugin.gui.GuiManager;
import com.feedbackplugin.listener.BookListener;
import com.feedbackplugin.listener.ChatInputListener;
import com.feedbackplugin.listener.GuiListener;
import com.feedbackplugin.listener.PlayerListener;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Level;

/**
 * 反馈插件主类 —— Folia 26.3 / Paper 26.3 兼容版本。
 *
 * 兼容性设计要点：
 * 1. plugin.yml 中声明 folia-supported: true，使 Folia 正常加载本插件；
 * 2. 全程不使用 BukkitScheduler（在 Folia 上会抛 UnsupportedOperationException），
 *    仅使用 Paper/Folia 共有的区域调度器与异步调度器；
 * 3. 玩家数据（冷却时间）使用 ConcurrentHashMap 存储，跨区域线程安全；
 * 4. 持久化写入通过 AsyncScheduler 执行，不阻塞任何区域线程；
 * 5. 所有 GUI 事件与书本事件均运行在玩家所属区域线程，直接操作玩家对象是安全的。
 *
 * 功能：玩家可通过 GUI / 命令 / 成书提交反馈；管理员可通过 GUI 查看全部反馈、
 * 标记已读、删除反馈、清空数据，并可查看统计信息与配置中心。
 */
public final class FeedbackPlugin extends JavaPlugin {

    private PluginConfig config;
    private FeedbackStorage storage;
    private GuiManager guiManager;
    private final java.util.Map<java.util.UUID, Long> cooldowns = new java.util.concurrent.ConcurrentHashMap<>();
    /** 插件关闭标志：异步任务据此判断是否可以继续安排写盘 */
    private volatile boolean disabling = false;

    /** 插件是否正在关闭（供配置/存储的异步保存逻辑判断） */
    public boolean isDisabling() {
        return disabling;
    }

    @Override
    public void onEnable() {
        try {
            config = new PluginConfig(this);
            config.reload();

            storage = new FeedbackStorage(this, config);
            storage.load();

            guiManager = new GuiManager(this, config, storage);

            // 注册命令
            FeedbackCommand feedbackCommand = new FeedbackCommand(this);
            getCommand("feedback").setExecutor(feedbackCommand);
            getCommand("feedback").setTabCompleter(feedbackCommand);
            FeedbackAdminCommand adminCommand = new FeedbackAdminCommand(this);
            getCommand("feedbackadmin").setExecutor(adminCommand);
            getCommand("feedbackadmin").setTabCompleter(adminCommand);

            // 注册监听器
            getServer().getPluginManager().registerEvents(new GuiListener(this), this);
            getServer().getPluginManager().registerEvents(new BookListener(this), this);
            getServer().getPluginManager().registerEvents(new PlayerListener(this), this);
            getServer().getPluginManager().registerEvents(new ChatInputListener(this), this);

            getLogger().info("反馈插件已启用 - 版本 " + getPluginMeta().getVersion());
            getLogger().info("命令：/feedback（玩家反馈）、/feedbackadmin（管理员面板）");
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "插件启用失败，请检查配置与运行环境", e);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        disabling = true;
        try {
            if (storage != null) {
                storage.shutdownSave();
            }
            if (config != null) {
                config.shutdownSave();
                config.saveMessages();
            }
            cooldowns.clear();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "插件关闭时保存数据失败", e);
        }
        getLogger().info("反馈插件已卸载");
    }

    public PluginConfig getPluginConfig() {
        return config;
    }

    public FeedbackStorage getStorage() {
        return storage;
    }

    public GuiManager getGuiManager() {
        return guiManager;
    }

    /** 获取冷却字典（供监听器清理） */
    public java.util.Map<java.util.UUID, Long> getCooldowns() {
        return cooldowns;
    }

    /** 获取玩家剩余冷却秒数，0 表示可以提交 */
    public int getCooldownRemaining(java.util.UUID uuid) {
        Long last = cooldowns.get(uuid);
        if (last == null) {
            return 0;
        }
        int seconds = config.getCooldownSeconds();
        long elapsed = (System.currentTimeMillis() - last) / 1000L;
        if (elapsed >= seconds) {
            cooldowns.remove(uuid);
            return 0;
        }
        return (int) (seconds - elapsed);
    }

    /** 标记玩家已提交反馈，开始冷却 */
    public void markSubmitted(java.util.UUID uuid) {
        cooldowns.put(uuid, System.currentTimeMillis());
    }
}
