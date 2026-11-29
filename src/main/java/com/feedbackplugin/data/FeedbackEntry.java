package com.feedbackplugin.data;

import java.util.UUID;

/**
 * 单条反馈数据的记录。
 * 除只读字段（final）外，唯一可变的 read 状态使用 volatile 修饰，
 * 保证跨区域线程读写时的可见性。
 */
public final class FeedbackEntry {

    private final int id;
    private final UUID playerUuid;
    private final String playerName;
    private final String category;
    private final String content;
    private final long timestamp;
    private volatile boolean read;

    public FeedbackEntry(int id, UUID playerUuid, String playerName, String category,
                         String content, long timestamp, boolean read) {
        this.id = id;
        this.playerUuid = playerUuid;
        this.playerName = playerName;
        this.category = category;
        this.content = content;
        this.timestamp = timestamp;
        this.read = read;
    }

    public int getId() {
        return id;
    }

    public UUID getPlayerUuid() {
        return playerUuid;
    }

    public String getPlayerName() {
        return playerName;
    }

    public String getCategory() {
        return category;
    }

    public String getContent() {
        return content;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public boolean isRead() {
        return read;
    }

    public void setRead(boolean read) {
        this.read = read;
    }
}
