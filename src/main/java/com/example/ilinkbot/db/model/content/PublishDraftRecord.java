package com.example.ilinkbot.db.model.content;

import java.time.OffsetDateTime;

public record PublishDraftRecord(
    long id,
    long userId,
    Long dailyContentPlanId,
    String title,
    String body,
    String topicTagsJson,
    String coverCopy,
    String status,
    String platformType,
    String uniqueKey,
    String source,
    String riskWarnings,
    String validationResult,
    String publishedUrl,
    OffsetDateTime publishedAt,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt
) {}
