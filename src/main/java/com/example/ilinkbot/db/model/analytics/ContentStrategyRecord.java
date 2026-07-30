package com.example.ilinkbot.db.model.analytics;

import java.time.OffsetDateTime;

public record ContentStrategyRecord(
    long id,
    long userId,
    String strategyWeekStart,
    String strategyJson,
    String status,
    String uniqueKey,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt
) {}
