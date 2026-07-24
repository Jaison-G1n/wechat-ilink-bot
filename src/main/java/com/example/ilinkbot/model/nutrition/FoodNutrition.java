package com.example.ilinkbot.model.nutrition;

import java.math.BigDecimal;

/** 天聚数行返回的每 100 克食物主要营养数据。 */
public record FoodNutrition(
        String name,
        String category,
        BigDecimal calories,
        BigDecimal proteinGrams,
        BigDecimal fatGrams,
        BigDecimal carbohydrateGrams,
        BigDecimal fiberGrams
) {
}
