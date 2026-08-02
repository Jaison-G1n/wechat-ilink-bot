package com.example.ilinkbot.db.model.content;

/** A weekly progress notification waiting for a fresh iLink reply context. */
public record PendingWechatNotificationRecord(
        long id,
        long userId,
        long weeklyTaskId,
        String content
) {
}
