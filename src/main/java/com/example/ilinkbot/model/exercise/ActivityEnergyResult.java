package com.example.ilinkbot.model.exercise;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ActivityEnergyResult(
    boolean success,
    String activityType,
    String activityName,
    Integer durationMinutes,
    Double distanceKm,
    Double activityCalories,
    String errorCode,
    String errorMessage
) {
    public static ActivityEnergyResult success(String type, String name,
                                                int duration, Double distance, double calories) {
        return new ActivityEnergyResult(true, type, name, duration, distance, calories, null, null);
    }

    public static ActivityEnergyResult failure(String errorCode, String errorMessage) {
        return new ActivityEnergyResult(false, null, null, null, null, null, errorCode, errorMessage);
    }
}
