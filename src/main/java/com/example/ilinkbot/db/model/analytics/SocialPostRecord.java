package com.example.ilinkbot.db.model.analytics;

import java.time.OffsetDateTime;

public record SocialPostRecord(
    long id,
    long userId,
    Long draftId,
    String postUrl,
    String platformType,
    OffsetDateTime publishedAt,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt
) {}
