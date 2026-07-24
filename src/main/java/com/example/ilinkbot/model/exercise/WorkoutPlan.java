package com.example.ilinkbot.model.exercise;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record WorkoutPlan(
    boolean success,
    Long planId,
    Double targetCalories,
    Double totalEstimatedCalories,
    List<WorkoutItem> workouts,
    String errorCode,
    String errorMessage
) {
    public static WorkoutPlan success(Long planId, double targetCalories, double totalEstimated, List<WorkoutItem> workouts) {
        return new WorkoutPlan(true, planId, targetCalories, totalEstimated, List.copyOf(workouts), null, null);
    }

    public static WorkoutPlan failure(String errorCode, String errorMessage) {
        return new WorkoutPlan(false, null, null, null, null, errorCode, errorMessage);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record WorkoutItem(
        String type,
        String name,
        Integer durationMinutes,
        String intensity,
        Integer sets,
        Integer repetitions,
        Double estimatedCaloriesBurned
    ) {}
}
