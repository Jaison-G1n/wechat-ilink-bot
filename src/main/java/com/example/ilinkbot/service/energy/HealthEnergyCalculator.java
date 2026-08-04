package com.example.ilinkbot.service.energy;

import com.example.ilinkbot.model.energy.ActivityLevel;
import com.example.ilinkbot.model.energy.BiologicalSex;
import com.example.ilinkbot.model.energy.EnergyGoal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;

/**
 * 纯计算组件：BMR（Mifflin-St Jeor）、维持能量和目标摄入调整。
 * 不依赖数据库、模型或任何业务服务，供 EnergyInService 与
 * HealthGoalPlanningSkill 共用。目标热量与实际摄入保持分离。
 */
@Component
public class HealthEnergyCalculator {

    static final BigDecimal MAX_FAT_LOSS_ADJUSTMENT = BigDecimal.valueOf(500);
    static final BigDecimal MAX_MUSCLE_GAIN_ADJUSTMENT = BigDecimal.valueOf(300);
    private static final BigDecimal FAT_LOSS_RATE = new BigDecimal("0.20");
    private static final BigDecimal MUSCLE_GAIN_RATE = new BigDecimal("0.15");

    public record EnergyTargets(
            BigDecimal bmr,
            BigDecimal activityFactor,
            BigDecimal maintenance,
            EnergyGoal goal,
            BigDecimal adjustment,
            BigDecimal proposedTarget,
            BigDecimal target
    ) {
    }

    /** 成年人 Mifflin-St Jeor 基础代谢，四舍五入到整数。 */
    public BigDecimal calculateBmr(BiologicalSex sex, BigDecimal weightKg, BigDecimal heightCm, BigDecimal ageYears) {
        BigDecimal result = weightKg.multiply(BigDecimal.TEN)
                .add(heightCm.multiply(BigDecimal.valueOf(6.25)))
                .subtract(ageYears.multiply(BigDecimal.valueOf(5)));
        return rounded(result.add(sex == BiologicalSex.MALE
                ? BigDecimal.valueOf(5)
                : BigDecimal.valueOf(-161)));
    }

    /** 计算维持能量、目标调整量与最终每日计划摄入目标。 */
    public EnergyTargets calculateTargets(
            BiologicalSex sex,
            BigDecimal weightKg,
            BigDecimal heightCm,
            BigDecimal ageYears,
            ActivityLevel activityLevel,
            EnergyGoal goal
    ) {
        BigDecimal bmr = calculateBmr(sex, weightKg, heightCm, ageYears);
        BigDecimal maintenance = rounded(bmr.multiply(activityLevel.factor()));
        BigDecimal adjustment = rounded(goalAdjustment(goal));
        if (goal == EnergyGoal.FAT_LOSS) {
            adjustment = maintenance.multiply(FAT_LOSS_RATE).min(MAX_FAT_LOSS_ADJUSTMENT).negate();
        } else if (goal == EnergyGoal.MUSCLE_GAIN) {
            adjustment = maintenance.multiply(MUSCLE_GAIN_RATE).min(MAX_MUSCLE_GAIN_ADJUSTMENT);
        }
        adjustment = rounded(adjustment);
        BigDecimal proposedTarget = rounded(maintenance.add(adjustment));
        BigDecimal target = proposedTarget.max(bmr);
        return new EnergyTargets(bmr, activityLevel.factor(), maintenance, goal, adjustment, proposedTarget, target);
    }

    /** 将成人目标映射为固定能量调整量。 */
    private BigDecimal goalAdjustment(EnergyGoal goal) {
        return switch (goal) {
            case MAINTENANCE, FAT_LOSS, MUSCLE_GAIN -> BigDecimal.ZERO;
        };
    }

    /** 将展示给模型的热量统一四舍五入到整数。 */
    private BigDecimal rounded(BigDecimal value) {
        return value.setScale(0, RoundingMode.HALF_UP);
    }
}
