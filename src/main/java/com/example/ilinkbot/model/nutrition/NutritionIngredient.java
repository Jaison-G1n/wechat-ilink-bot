package com.example.ilinkbot.model.nutrition;

import java.math.BigDecimal;

/** 用户希望计算的单项食材、数量和单位。 */
public record NutritionIngredient(String name, BigDecimal quantity, String unit) {
}
