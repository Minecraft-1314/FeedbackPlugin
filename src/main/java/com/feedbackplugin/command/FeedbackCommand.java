package com.feedbackplugin.command;

import com.feedbackplugin.FeedbackPlugin;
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

/**
 * /feedback 命令处理器 —— 面向普通玩家：打开菜单、查看自己的反馈、查看帮助。
 * GUI 的打开通过 player.getScheduler() 调度到玩家所属区域线程，Folia 与 Paper 均安全。
 */
public final class FeedbackCommand implements CommandExecutor, TabCompleter {

    private final FeedbackPlugin plugin;

    public FeedbackCommand(FeedbackPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "menu" : args[0].toLowerCase(java.util.Locale.ROOT);
        switch (sub) {
            case "menu" -> {
                if (!(sender instanceof Player player)) {
                    MessageUtil.send(sender, plugin.getPluginConfig().msg("player-only"));
                    return true;
                }
                if (!player.hasPermission("feedback.use")) {
                    MessageUtil.send(sender, plugin.getPluginConfig().msg("no-permission"));
                    return true;
                }
                player.getScheduler().run(plugin, task -> plugin.getGuiManager().openPlayerMenu(player), null);
            }
            case "view" -> {
                if (!(sender instanceof Player player)) {
                    MessageUtil.send(sender, plugin.getPluginConfig().msg("player-only"));
                    return true;
                }
                if (!player.hasPermission("feedback.use")) {
                    MessageUtil.send(sender, plugin.getPluginConfig().msg("no-permission"));
                    return true;
                }
                player.getScheduler().run(plugin, task -> plugin.getGuiManager().openMyFeedback(player, 0), null);
            }
            case "help" -> {
                MessageUtil.send(sender, plugin.getPluginConfig().msg("help-header"));
                MessageUtil.send(sender, plugin.getPluginConfig().msgList("help-player"));
                if (sender.hasPermission("feedback.admin")) {
                    MessageUtil.send(sender, plugin.getPluginConfig().msgList("help-admin"));
                }
            }
            case "about" -> MessageUtil.send(sender, plugin.getPluginConfig().msgList("about"));
            default -> MessageUtil.send(sender, plugin.getPluginConfig().msg("unknown-command"));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return Collections.emptyList();
        List<String> subs = new ArrayList<>(Arrays.asList("menu", "view", "help", "about"));
        String prefix = args[0].toLowerCase(java.util.Locale.ROOT);
        subs.removeIf(s -> !s.startsWith(prefix));
        return subs;
    }
}
