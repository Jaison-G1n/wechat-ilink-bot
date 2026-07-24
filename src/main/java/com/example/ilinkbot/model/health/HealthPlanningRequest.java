package com.example.ilinkbot.model.health;

import com.example.ilinkbot.model.exercise.RecordActivityRequest;
import java.util.List;

public record HealthPlanningRequest(
        Integer peopleCount,
        Integer availableMinutes,
        Double budget,
        List<String> equipment,
        String location,
        String maxIntensity,
        String dietaryRestrictions,
        Double consumedCalories,
        List<Ingredient> availableIngredients,
        List<RecordActivityRequest> completedActivities,
        boolean persistCompletedActivities,
        boolean saveWorkoutPlan,
        String userStatement
) {
    public HealthPlanningRequest {
        equipment = equipment == null ? List.of() : List.copyOf(equipment);
        availableIngredients = availableIngredients == null ? List.of() : List.copyOf(availableIngredients);
        completedActivities = completedActivities == null ? List.of() : List.copyOf(completedActivities);
    }
}
