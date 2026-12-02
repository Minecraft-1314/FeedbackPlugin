package com.feedbackplugin.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * 消息工具类：负责 § 颜色代码与 Adventure 组件之间的转换与发送。
 * 所有发送均为线程安全，可在任意调度器线程中调用。
 */
public final class MessageUtil {

    private static final LegacyComponentSerializer SERIALIZER = LegacyComponentSerializer.legacySection();

    private MessageUtil() {
    }

    /** 将带 § 颜色代码的字符串转换为 Adventure 组件 */
    public static Component component(String text) {
        if (text == null || text.isEmpty()) {
            return Component.empty();
        }
        return SERIALIZER.deserialize(text);
    }

    /** 向命令发送者发送一条消息 */
    public static void send(CommandSender sender, String text) {
        if (sender == null || text == null) {
            return;
        }
        try {
            sender.sendMessage(component(text));
        } catch (Exception ignored) {
            // 发送者可能已断开连接，忽略
        }
    }

    /** 向命令发送者发送多条消息 */
    public static void send(CommandSender sender, List<String> texts) {
        if (sender == null || texts == null) {
            return;
        }
        for (String text : texts) {
            send(sender, text);
        }
    }

    /** 将字符串中的占位符替换为实际值 */
    public static String replace(String text, String... pairs) {
        if (text == null) {
            return "";
        }
        String result = text;
        if (pairs != null) {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                String key = pairs[i];
                String value = pairs[i + 1];
                if (key != null && value != null) {
                    // 调用方可能传 "id" 或 "{id}" 两种形式，统一成不带花括号的 key，
                    // 再只包一层花括号去替换，避免 "{{id}}" 这种永远不会命中的查找。
                    String normalized = key.replace("{", "").replace("}", "");
                    result = result.replace("{" + normalized + "}", value);
                }
            }
        }
        return result;
    }

    /** 去除字符串中的颜色代码，用于保存到数据文件 */
    public static String stripColor(String text) {
        if (text == null) {
            return "";
        }
        return PlainTextComponentSerializer.plainText().serialize(SERIALIZER.deserialize(text));
    }
}
