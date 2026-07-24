package com.example.ilinkbot.db.model;

import java.time.OffsetDateTime;

public record UserHealthProfileRecord(
    long id,
    long userId,
    double weightKg,
    Double heightCm,
    Integer age,
    String gender,
    String activityLevel,
    String goal,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt
) {}
