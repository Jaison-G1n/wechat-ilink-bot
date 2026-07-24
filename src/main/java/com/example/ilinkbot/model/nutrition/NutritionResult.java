package com.example.ilinkbot.model.nutrition;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;

/** NutritionTool 返回给模型的结构化营养估算，不包含聊天话术。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NutritionResult(
        boolean success,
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

    /** 创建完整的营养计算成功结果。 */
    public static NutritionResult success(
            BigDecimal totalCalories,
            BigDecimal protein,
            BigDecimal fat,
            BigDecimal carbohydrate,
            BigDecimal fiber,
            int servings,
            List<IngredientNutrition> ingredients
    ) {
        BigDecimal divisor = BigDecimal.valueOf(servings);
        return new NutritionResult(
                true, totalCalories, protein, fat, carbohydrate, fiber, servings,
                divide(totalCalories, divisor), divide(protein, divisor), divide(fat, divisor),
                divide(carbohydrate, divisor), divide(fiber, divisor),
                List.copyOf(ingredients), List.of(), List.of("营养数据为基于每100克可食部分的估算值"), null, null
        );
    }

    /** 创建需要用户补充全部缺失克数的结果。 */
    public static NutritionResult weightRequired(List<MissingWeight> missingWeights) {
        return new NutritionResult(
                false, null, null, null, null, null, null,
                null, null, null, null, null, List.of(), List.copyOf(missingWeights), List.of(),
                "WEIGHT_REQUIRED", "部分食材需要提供克数"
        );
    }

    /** 创建不包含计算数据的结构化失败结果。 */
    public static NutritionResult failure(String errorCode, String errorMessage) {
        return new NutritionResult(
                false, null, null, null, null, null, null,
                null, null, null, null, null, List.of(), List.of(), List.of(), errorCode, errorMessage
        );
    }

    /** 计算并保留两位小数的每人份营养数据。 */
    private static BigDecimal divide(BigDecimal value, BigDecimal divisor) {
        return value.divide(divisor, 2, java.math.RoundingMode.HALF_UP);
    }
}
