package com.example.ilinkbot.db.model.analytics;

import java.time.OffsetDateTime;

public record StrategyChangeLogRecord(
    long id,
    long strategyId,
    String changeField,
    String beforeValue,
    String afterValue,
    String reason,
    String status,
    OffsetDateTime createdTime
) {}
