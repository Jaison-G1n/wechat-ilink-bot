package com.example.ilinkbot.model.energy;

import java.math.BigDecimal;

/** EnergyInTool 的六项固定输入。年龄按年表示，允许小数。 */
public record EnergyInRequest(
        BiologicalSex sex,
        BigDecimal ageYears,
        BigDecimal heightCm,
        BigDecimal weightKg,
        ActivityLevel activityLevel,
        EnergyGoal goal
) {
}
