package com.feedbackplugin.listener;

import com.feedbackplugin.FeedbackPlugin;
import com.feedbackplugin.util.MessageUtil;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

/**
 * 聊天输入监听器 —— 处理管理员在配置中心通过聊天栏输入的配置值（如消息前缀）。
 *
 * 注意：AsyncPlayerChatEvent 运行在异步线程，因此：
 * 1. 编辑状态读取自 ConcurrentHashMap，线程安全；
 * 2. 配置写入与重新打开 GUI 必须通过 player.getScheduler() 调度回玩家所属区域线程，
 *    绝不能在异步线程调用 openInventory 或修改 Bukkit 配置。
 */
public final class ChatInputListener implements Listener {

    private final FeedbackPlugin plugin;

    public ChatInputListener(FeedbackPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        // 原子取出编辑项：ConcurrentHashMap.remove 线程安全，避免并发下多条消息被误吞
        String path = plugin.getGuiManager().getEditingConfig().remove(player.getUniqueId());
        if (path == null) {
            return;
        }
        // 吞掉该条聊天消息，不让其广播到服务器
        event.setCancelled(true);
        // 支持用 & 输入颜色代码（&a 转为 §a），便于配置 GUI 标题文字
        final String input = MessageUtil.stripColor(event.getMessage()).trim().replace('&', '§');
        player.getScheduler().run(plugin, task -> {
            if (player.isOnline()) {
                plugin.getGuiManager().handleChatInput(player, path, input);
            }
        }, null);
    }
}
