package com.example.ilinkbot.model.energy;

import java.math.BigDecimal;

/** 日常活动等级及对应的总能量消耗系数。 */
public enum ActivityLevel {
    SEDENTARY("1.20"),
    LIGHTLY_ACTIVE("1.375"),
    MODERATELY_ACTIVE("1.55"),
    VERY_ACTIVE("1.725"),
    EXTRA_ACTIVE("1.90");

    private final BigDecimal factor;

    ActivityLevel(String factor) {
        this.factor = new BigDecimal(factor);
    }

    /** 返回用于将基础代谢换算为维持能量的活动系数。 */
    public BigDecimal factor() {
        return factor;
    }
}
