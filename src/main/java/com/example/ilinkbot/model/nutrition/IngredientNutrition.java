package com.example.ilinkbot.model.nutrition;

import java.math.BigDecimal;

/** 单项食材按实际克数折算后的营养结果。 */
public record IngredientNutrition(
        String requestedName,
        String matchedName,
        String category,
        BigDecimal quantityGrams,
        BigDecimal calories,
        BigDecimal proteinGrams,
        BigDecimal fatGrams,
        BigDecimal carbohydrateGrams,
        BigDecimal fiberGrams
) {
}
