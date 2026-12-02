package com.feedbackplugin.listener;

import com.feedbackplugin.FeedbackPlugin;
import com.feedbackplugin.gui.GuiManager;
import com.feedbackplugin.util.MessageUtil;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.persistence.PersistentDataContainer;

import java.util.List;

/**
 * 成书编辑监听器 —— 处理玩家通过书本界面自定义输入反馈内容。
 *
 * 识别机制：本插件发放的书本在 PersistentDataContainer 中写入了持有人 UUID 与分类，
 * 签封时据此判断书本归属，避免玩家签封其他书本时误提交反馈；全局 pendingCategory
 * 仅作为分类的兜底来源与状态清理手段。
 * 签封书本时（isSigning）读取全部书页作为反馈内容，随后取消签封事件、自行提交数据，
 * 并按 PDC 标记从玩家背包中移除该反馈书本——否则签封生成的成书会残留在背包中。
 * 校验失败时同样取消签封事件，但保留书本以便玩家修改后重新提交。
 */
public final class BookListener implements Listener {

    private final FeedbackPlugin plugin;

    public BookListener(FeedbackPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBookEdit(PlayerEditBookEvent event) {
        Player player = event.getPlayer();
        // 仅处理签封动作；普通关闭（保存草稿）不提交
        if (!event.isSigning()) {
            return;
        }
        BookMeta meta = event.getNewBookMeta();
        if (meta == null) {
            return;
        }

        // 只处理本插件发放的书本：读取 PersistentDataContainer 标记
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        String owner = pdc.get(GuiManager.BOOK_KEY, GuiManager.STRING_TYPE);
        if (owner == null || !owner.equals(player.getUniqueId().toString())) {
            return;
        }
        String category = pdc.get(GuiManager.CATEGORY_KEY, GuiManager.STRING_TYPE);
        if (category == null || category.isBlank()) {
            // 兜底：兼容旧书或从全局待提交分类取
            category = plugin.getGuiManager().consumePendingCategory(player.getUniqueId());
        }
        if (category == null || category.isBlank()) {
            category = "自由输入";
        }

        StringBuilder content = new StringBuilder();
        List<String> pages = meta.getPages();
        if (pages != null) {
            for (String page : pages) {
                if (page == null || page.isBlank()) {
                    continue;
                }
                if (content.length() > 0) {
                    content.append("\n");
                }
                content.append(MessageUtil.stripColor(page));
            }
        }
        String text = content.toString().trim();
        int maxLength = plugin.getPluginConfig().getMaxContentLength();
        if (text.isEmpty()) {
            event.setCancelled(true);
            MessageUtil.send(player, plugin.getPluginConfig().msg("feedback-empty"));
            return;
        }
        if (text.length() > maxLength) {
            event.setCancelled(true);
            MessageUtil.send(player, plugin.getPluginConfig().msg("feedback-too-long",
                    "{max}", String.valueOf(maxLength)));
            return;
        }

        int remaining = plugin.getCooldownRemaining(player.getUniqueId());
        if (remaining > 0) {
            event.setCancelled(true);
            MessageUtil.send(player, plugin.getPluginConfig().msg("cooldown",
                    "{seconds}", String.valueOf(remaining)));
            return;
        }

        // 数据已自行提交：取消 Bukkit 的签封（否则会额外生成一本成书残留在背包），
        // 并按 PDC 标记移除本插件发放的反馈书本
        event.setCancelled(true);

        // 在玩家所属区域线程中移除反馈书本，使其在客户端下一次背包同步时消失
        plugin.getServer().getGlobalRegionScheduler().execute(plugin, () ->
                plugin.getGuiManager().removeFeedbackBooks(player));

        // 清理可能残留的全局标记
        plugin.getGuiManager().consumePendingCategory(player.getUniqueId());
        int id = plugin.getStorage().add(player.getUniqueId(), player.getName(), category, text);
        plugin.markSubmitted(player.getUniqueId());
        if (plugin.getPluginConfig().isDebug()) {
            plugin.getLogger().info("[调试] 收到反馈 #" + id + " 来自 " + player.getName()
                    + " 分类=" + category + " 内容=" + text);
        }

        if (plugin.getPluginConfig().isNotifyPlayerOnSubmit()) {
            MessageUtil.send(player, plugin.getPluginConfig().msg("feedback-sent", "{id}", String.valueOf(id)));
        }
        if (plugin.getPluginConfig().isNotifyAdminOnSubmit()) {
            String notify = plugin.getPluginConfig().msg("admin-notify",
                    "{player}", player.getName(), "{category}", category,
                    "{content}", text, "{id}", String.valueOf(id));
            for (Player admin : plugin.getServer().getOnlinePlayers()) {
                // 仅拥有完整管理权限者才接收含反馈内容的通知，避免泄露隐私
                if (admin.hasPermission("feedback.admin")) {
                    MessageUtil.send(admin, notify);
                }
            }
        }
    }
}
