package com.feedbackplugin.listener;

import com.feedbackplugin.FeedbackPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * 玩家生命周期监听器：玩家退出时清理冷却数据，防止长时间在线导致的内存累积。
 */
public final class PlayerListener implements Listener {

    private final FeedbackPlugin plugin;

    public PlayerListener(FeedbackPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        // 冷却字典与 GUI 临时状态均为 ConcurrentHashMap，此处清理线程安全
        java.util.UUID uuid = event.getPlayer().getUniqueId();
        plugin.getCooldowns().remove(uuid);
        if (plugin.getGuiManager() != null) {
            plugin.getGuiManager().cleanupPlayer(uuid);
        }
    }
}
