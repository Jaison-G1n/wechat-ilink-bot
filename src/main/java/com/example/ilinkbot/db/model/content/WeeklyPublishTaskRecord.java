package com.example.ilinkbot.db.model.content;

import java.time.OffsetDateTime;

/** 持久化一周内容发布任务，跨微信消息保存确认状态。 */
public record WeeklyPublishTaskRecord(
        long id,
        long userId,
        long weeklyPlanId,
        String status,
        String publishTime,
        String timezone,
        String uniqueKey,
        String lastError,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
