package com.example.ilinkbot.service.exercise;

import com.example.ilinkbot.model.exercise.EnergyOutResult;
import com.example.ilinkbot.model.exercise.ExerciseEnergyEstimate;
import com.example.ilinkbot.model.exercise.UserHealthStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Deterministic MET-based exercise energy calculations. */
@Service
public class EnergyOutService {

    private static final BigDecimal MET_OXYGEN_FACTOR = new BigDecimal("3.5");
    private static final BigDecimal KCAL_DIVISOR = new BigDecimal("200");
    private static final BigDecimal ERROR_RATE = new BigDecimal("0.15");
    private static final Map<String, Map<String, BigDecimal>> MET_VALUES = Map.of(
            "WALKING", intensity("2.8", "3.8", "5.0"),
            "RUNNING", intensity("6.5", "8.3", "11.0"),
            "CYCLING", intensity("4.3", "7.0", "10.0"),
            "SWIMMING", intensity("4.8", "6.0", "9.8"),
            "STRENGTH", intensity("3.0", "3.5", "6.0")
    );
    private static final Map<String, BigDecimal> GOAL_MET = Map.of(
            "MAINTENANCE", new BigDecimal("3.8"),
            "MAINTAIN", new BigDecimal("3.8"),
            "FAT_LOSS", new BigDecimal("5.0"),
            "MUSCLE_GAIN", new BigDecimal("3.5"),
            "WEIGHT_GAIN", new BigDecimal("3.5")
    );

    public EnergyOutResult calculate(UserHealthStatus status, Integer availableMinutes) {
        if (status == null || status.getWeightKg() == null || status.getWeightKg() <= 0) {
            return EnergyOutResult.failure("INVALID_WEIGHT", "user weight is required and must be positive");
        }
        if (!StringUtils.hasText(status.getSex())) {
            return EnergyOutResult.failure("INVALID_SEX", "user sex is required (MALE/FEMALE)");
        }
        if (!StringUtils.hasText(status.getActivityLevel())) {
            return EnergyOutResult.failure("INVALID_ACTIVITY_LEVEL", "activity level is required");
        }
        if (!StringUtils.hasText(status.getGoal())) {
            return EnergyOutResult.failure("INVALID_GOAL", "goal is required");
        }
        if (availableMinutes == null || availableMinutes <= 0) {
            return EnergyOutResult.failure("INVALID_DURATION", "availableMinutes is required and must be positive");
        }
        BigDecimal met = GOAL_MET.get(normalize(status.getGoal()));
        if (met == null) {
            return EnergyOutResult.failure("INVALID_GOAL", "unsupported goal");
        }
        BigDecimal planned = calories(met, status.getWeightKg(), availableMinutes);
        return EnergyOutResult.success(
                oneDecimal(planned).doubleValue(),
                oneDecimal(planned.multiply(BigDecimal.ONE.subtract(ERROR_RATE))).doubleValue(),
                oneDecimal(planned.multiply(BigDecimal.ONE.add(ERROR_RATE))).doubleValue(),
                "基于可用时间、体重和固定MET的参考估算"
        );
    }

    public ExerciseEnergyEstimate estimate(
            String exerciseType,
            String intensityValue,
            Double weightKg,
            Integer durationMinutes
    ) {
        if (weightKg == null || weightKg <= 0) {
            return ExerciseEnergyEstimate.failure("INVALID_WEIGHT", "weightKg must be positive");
        }
        if (durationMinutes == null || durationMinutes <= 0) {
            return ExerciseEnergyEstimate.failure("INVALID_DURATION", "durationMinutes must be positive");
        }
        String type = normalize(exerciseType);
        String level = normalizeIntensity(intensityValue);
        Map<String, BigDecimal> levels = MET_VALUES.get(type);
        if (levels == null) {
            return ExerciseEnergyEstimate.failure("UNSUPPORTED_EXERCISE", "unsupported exercise type");
        }
        BigDecimal met = levels.get(level);
        if (met == null) {
            return ExerciseEnergyEstimate.failure("INVALID_INTENSITY", "intensity must be LOW, MODERATE or HIGH");
        }
        BigDecimal estimate = calories(met, weightKg, durationMinutes);
        return ExerciseEnergyEstimate.success(
                type,
                level,
                durationMinutes,
                oneDecimal(estimate).doubleValue(),
                oneDecimal(estimate.multiply(BigDecimal.ONE.subtract(ERROR_RATE))).doubleValue(),
                oneDecimal(estimate.multiply(BigDecimal.ONE.add(ERROR_RATE))).doubleValue()
        );
    }

    public String normalizeIntensity(String value) {
        String normalized = normalize(value);
        return "MEDIUM".equals(normalized) ? "MODERATE" : normalized;
    }

    private BigDecimal calories(BigDecimal met, double weightKg, int durationMinutes) {
        return met.multiply(MET_OXYGEN_FACTOR)
                .multiply(BigDecimal.valueOf(weightKg))
                .divide(KCAL_DIVISOR, 8, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(durationMinutes));
    }

    private BigDecimal oneDecimal(BigDecimal value) {
        return value.setScale(1, RoundingMode.HALF_UP);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static Map<String, BigDecimal> intensity(String low, String moderate, String high) {
        return Map.of(
                "LOW", new BigDecimal(low),
                "MODERATE", new BigDecimal(moderate),
                "HIGH", new BigDecimal(high)
        );
    }
}
