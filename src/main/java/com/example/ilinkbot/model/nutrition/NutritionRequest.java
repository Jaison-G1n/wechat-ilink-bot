package com.example.ilinkbot.model.nutrition;

import java.util.List;

/** 一顿饭的营养计算请求；servings 表示整份食材可供几人食用。 */
public record NutritionRequest(List<NutritionIngredient> ingredients, Integer servings) {
}
