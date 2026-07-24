package com.example.ilinkbot.model.health;

import com.example.ilinkbot.model.energy.EnergyInResult;
import com.example.ilinkbot.model.exercise.EnergyOutResult;
import com.example.ilinkbot.model.exercise.WorkoutPlan;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record HealthPlanningResult(
        boolean success,
        ProfileSummary profile,
        EnergyInResult energyIn,
        Double dinnerCaloriesMin,
        Double dinnerCaloriesMax,
        RecipePlanResult mealPlan,
        NutritionResult nutrition,
        EnergyOutResult energyOut,
        WorkoutPlan workoutPlan,
        Double completedActivityCalories,
        List<String> adjustments,
        List<String> warnings,
        List<String> missingFields,
        String errorCode,
        String errorMessage
) {
    public HealthPlanningResult {
        adjustments = immutable(adjustments);
        warnings = immutable(warnings);
        missingFields = immutable(missingFields);
    }

    public static HealthPlanningResult failure(String code, String message, List<String> missing, List<String> warnings) {
        return new HealthPlanningResult(false, null, null, null, null, null, null, null, null, null,
                List.of(), warnings, missing, code, message);
    }

    public record ProfileSummary(String sex, Integer age, Double heightCm, Double weightKg,
            String goal, String activityLevel, String dietaryRestrictions) {}

    private static <T> List<T> immutable(List<T> values) {
        return values == null ? List.of() : List.copyOf(values);
    }
}

