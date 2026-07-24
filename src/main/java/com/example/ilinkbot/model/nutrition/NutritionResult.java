package com.example.ilinkbot.model.nutrition;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record NutritionResult(
        boolean success,
        boolean calculationComplete,
        BigDecimal knownCaloriesSubtotal,
        List<String> unknownIngredients,
        BigDecimal totalCalories,
        BigDecimal proteinGrams,
        BigDecimal fatGrams,
        BigDecimal carbohydrateGrams,
        BigDecimal fiberGrams,
        Integer servings,
        BigDecimal caloriesPerServing,
        BigDecimal proteinGramsPerServing,
        BigDecimal fatGramsPerServing,
        BigDecimal carbohydrateGramsPerServing,
        BigDecimal fiberGramsPerServing,
        List<IngredientNutrition> ingredients,
        List<MissingWeight> missingWeights,
        List<String> warnings,
        String errorCode,
        String errorMessage
) {
    public NutritionResult {
        unknownIngredients = immutable(unknownIngredients);
        ingredients = immutable(ingredients);
        missingWeights = immutable(missingWeights);
        warnings = immutable(warnings);
    }

    public static NutritionResult success(BigDecimal totalCalories, BigDecimal protein, BigDecimal fat,
            BigDecimal carbohydrate, BigDecimal fiber, int servings, List<IngredientNutrition> ingredients) {
        BigDecimal divisor = BigDecimal.valueOf(servings);
        return new NutritionResult(true, true, totalCalories, List.of(), totalCalories, protein, fat,
                carbohydrate, fiber, servings, divide(totalCalories, divisor), divide(protein, divisor),
                divide(fat, divisor), divide(carbohydrate, divisor), divide(fiber, divisor), ingredients,
                List.of(), List.of("营养数据为参考估算值。"), null, null);
    }

    public static NutritionResult partial(BigDecimal knownCaloriesSubtotal, int servings,
            List<IngredientNutrition> ingredients, List<String> unknownIngredients, List<String> warnings) {
        return new NutritionResult(true, false, knownCaloriesSubtotal, unknownIngredients, null, null, null,
                null, null, servings, null, null, null, null, null, ingredients, List.of(), warnings,
                null, null);
    }

    public static NutritionResult unavailable(List<String> unknownIngredients, List<String> warnings) {
        return new NutritionResult(false, false, BigDecimal.ZERO, unknownIngredients, null, null, null, null,
                null, null, null, null, null, null, null, List.of(), List.of(), warnings,
                "NUTRITION_UNAVAILABLE", "没有足够的已知食材数据完成营养估算");
    }

    public static NutritionResult weightRequired(List<MissingWeight> missingWeights) {
        return new NutritionResult(false, false, BigDecimal.ZERO, List.of(), null, null, null, null, null,
                null, null, null, null, null, null, List.of(), missingWeights, List.of(),
                "WEIGHT_REQUIRED", "部分食材需要明确的重量");
    }

    public static NutritionResult failure(String errorCode, String errorMessage) {
        return new NutritionResult(false, false, BigDecimal.ZERO, List.of(), null, null, null, null, null,
                null, null, null, null, null, null, List.of(), List.of(), List.of(), errorCode, errorMessage);
    }

    private static BigDecimal divide(BigDecimal value, BigDecimal divisor) {
        return value.divide(divisor, 2, RoundingMode.HALF_UP);
    }

    private static <T> List<T> immutable(List<T> values) {
        return values == null ? List.of() : List.copyOf(values);
    }
}
