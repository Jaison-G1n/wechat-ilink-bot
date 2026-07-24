package com.example.ilinkbot.db.model;

import java.time.OffsetDateTime;

public record WorkoutPlanItemRecord(
    long id,
    long planId,
    String exerciseType,
    String exerciseName,
    int durationMinutes,
    String intensity,
    Integer sets,
    Integer repetitions,
    double estimatedCalories,
    int sortOrder,
    OffsetDateTime createdAt
) {}
