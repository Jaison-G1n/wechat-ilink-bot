package com.example.ilinkbot.model.recipe;

import java.math.BigDecimal;

/** 菜单中用于采购和营养计算的一种精确食材用量。 */
public record PlannedIngredient(String name, BigDecimal quantity, String unit) {
}
