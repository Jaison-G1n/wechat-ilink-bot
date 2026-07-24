package com.example.ilinkbot.db.model;

import java.time.OffsetDateTime;

public record ExerciseEnergyLedgerRecord(
    long id,
    long userId,
    String recordDate,
    String entryType,
    double calories,
    String energyDirection,
    String sourceType,
    Long sourceId,
    String description,
    OffsetDateTime createdAt
) {}
