package com.example.ilinkbot.db.model;

import java.time.OffsetDateTime;

public record ActivityRecordRecord(
    long id,
    long userId,
    Long planItemId,
    String exerciseType,
    String exerciseName,
    int durationMinutes,
    Double distanceKm,
    String intensity,
    double actualCalories,
    String exerciseTime,
    String note,
    OffsetDateTime createdAt
) {}
