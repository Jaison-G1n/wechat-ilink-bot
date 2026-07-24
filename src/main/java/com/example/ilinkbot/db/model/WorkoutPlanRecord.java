package com.example.ilinkbot.db.model;

import java.time.OffsetDateTime;

public record WorkoutPlanRecord(
    long id,
    long userId,
    double totalTargetCalories,
    Double totalEstimatedCalories,
    String planDate,
    String status,
    String note,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt
) {}
