package com.feedbackplugin.command;

import com.feedbackplugin.FeedbackPlugin;
import com.feedbackplugin.data.FeedbackEntry;
import com.feedbackplugin.util.MessageUtil;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * /feedbackadmin 命令处理器 —— 管理员专用：GUI 面板、聊天列表、统计、重载、清空。
 * 所有子命令均要求 feedback.admin 权限（默认仅 OP 拥有）。
 */
public final class FeedbackAdminCommand implements CommandExecutor, TabCompleter {

    private final FeedbackPlugin plugin;

    public FeedbackAdminCommand(FeedbackPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("feedback.admin")) {
            MessageUtil.send(sender, plugin.getPluginConfig().msg("no-permission"));
            return true;
        }
        String sub = args.length == 0 ? "gui" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "gui" -> {
                if (!(sender instanceof Player player)) {
                    MessageUtil.send(sender, plugin.getPluginConfig().msg("player-only"));
                    return true;
                }
                player.getScheduler().run(plugin, task -> plugin.getGuiManager().openAdminList(player, 0), null);
            }
            case "list" -> {
                List<FeedbackEntry> list = plugin.getStorage().getAll();
                if (list.isEmpty()) {
                    MessageUtil.send(sender, plugin.getPluginConfig().msg("no-feedback"));
                    return true;
                }
                MessageUtil.send(sender, "§b§l=== 全部反馈（共 " + list.size() + " 条，未读 " + plugin.getStorage().unreadCount() + "）===");
                int count = 0;
                for (FeedbackEntry e : list) {
                    if (count++ >= 50) {
                        MessageUtil.send(sender, "§7……仅显示最近 50 条，更多请打开 §e/feedbackadmin gui");
                        break;
                    }
                    MessageUtil.send(sender, "§e#" + e.getId() + " §7" + (e.isRead() ? "§a[已读]" : "§c[未读]")
                            + " §b" + e.getPlayerName() + " §7- " + e.getCategory()
                            + " §8" + plugin.getStorage().formatTime(e.getTimestamp()));
                    MessageUtil.send(sender, "   §f" + MessageUtil.stripColor(e.getContent()).replace("\n", " "));
                }
            }
            case "stats" -> {
                if (!(sender instanceof Player player)) {
                    MessageUtil.send(sender, "§7反馈总数：" + plugin.getStorage().size() + "，未读：" + plugin.getStorage().unreadCount());
                    return true;
                }
                player.getScheduler().run(plugin, task -> plugin.getGuiManager().openAdminStats(player), null);
            }
            case "reload" -> {
                plugin.getPluginConfig().reload();
                MessageUtil.send(sender, plugin.getPluginConfig().msg("config-reloaded"));
            }
            case "clear" -> {
                plugin.getStorage().clear();
                MessageUtil.send(sender, plugin.getPluginConfig().msg("data-cleared"));
            }
            case "help" -> {
                MessageUtil.send(sender, plugin.getPluginConfig().msg("help-header"));
                MessageUtil.send(sender, plugin.getPluginConfig().msgList("help-admin"));
            }
            default -> MessageUtil.send(sender, plugin.getPluginConfig().msg("unknown-command"));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("feedback.admin")) return Collections.emptyList();
        if (args.length != 1) return Collections.emptyList();
        List<String> subs = new ArrayList<>(Arrays.asList("gui", "list", "stats", "reload", "clear", "help"));
        String prefix = args[0].toLowerCase(Locale.ROOT);
        subs.removeIf(s -> !s.startsWith(prefix));
        return subs;
    }
}
