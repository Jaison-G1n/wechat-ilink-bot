package com.example.ilinkbot.db.model;

import java.time.OffsetDateTime;

public record UserHealthProfileRecord(
    long id,
    long userId,
    Double weightKg,
    Double heightCm,
    Integer age,
    String gender,
    String activityLevel,
    String goal,
    String dietaryRestrictions,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt
) {}
