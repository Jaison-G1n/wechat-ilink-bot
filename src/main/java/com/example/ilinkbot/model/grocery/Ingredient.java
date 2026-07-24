package com.example.ilinkbot.model.grocery;

import java.math.BigDecimal;

/** 菜谱需求或冰箱库存中的一种食材。 */
public record Ingredient(String name, BigDecimal quantity, String unit) {
}
