package com.example.ilinkbot.model.exercise;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record EnergyOutResult(
    boolean success,
    Long userId,
    Double plannedExerciseCalories,
    Double minCalories,
    Double maxCalories,
    String calculationReason,
    String errorCode,
    String errorMessage
) {
    public static EnergyOutResult success(Long userId, double planned, double min, double max, String reason) {
        return new EnergyOutResult(true, userId, planned, min, max, reason, null, null);
    }

    public static EnergyOutResult failure(String errorCode, String errorMessage) {
        return new EnergyOutResult(false, null, null, null, null, null, errorCode, errorMessage);
    }
}
