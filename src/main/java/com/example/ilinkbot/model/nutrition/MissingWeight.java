package com.example.ilinkbot.model.nutrition;

import java.math.BigDecimal;

/** 无法稳定换算为克数、需要模型一次性向用户追问的食材。 */
public record MissingWeight(String name, BigDecimal originalQuantity, String originalUnit) {
}
