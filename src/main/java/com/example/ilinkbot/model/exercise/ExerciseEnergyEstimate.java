package com.example.ilinkbot.model.exercise;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ExerciseEnergyEstimate(
        boolean success,
        String exerciseType,
        String intensity,
        Integer durationMinutes,
        Double estimatedCaloriesBurned,
        Double minCalories,
        Double maxCalories,
        String errorCode,
        String errorMessage
) {
    public static ExerciseEnergyEstimate success(
            String type, String intensity, int minutes, double calories, double min, double max) {
        return new ExerciseEnergyEstimate(true, type, intensity, minutes, calories, min, max, null, null);
    }

    public static ExerciseEnergyEstimate failure(String code, String message) {
        return new ExerciseEnergyEstimate(false, null, null, null, null, null, null, code, message);
    }
}
