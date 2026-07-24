package com.example.ilinkbot.service.energy;

import com.example.ilinkbot.model.energy.BiologicalSex;
import com.example.ilinkbot.model.energy.EnergyGoal;
import com.example.ilinkbot.model.energy.EnergyInRequest;
import com.example.ilinkbot.model.energy.EnergyInResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/** 按年龄段公式估算基础代谢、维持能量和成人每日计划摄入能量。 */
@Service
public class EnergyInService {

    private static final BigDecimal MAX_FAT_LOSS_ADJUSTMENT = BigDecimal.valueOf(500);
    private static final BigDecimal MAX_MUSCLE_GAIN_ADJUSTMENT = BigDecimal.valueOf(300);
    private static final BigDecimal FAT_LOSS_RATE = new BigDecimal("0.20");
    private static final BigDecimal MUSCLE_GAIN_RATE = new BigDecimal("0.15");
    private static final BigDecimal ADULT_AGE = BigDecimal.valueOf(18);
    private static final BigDecimal MAX_AGE = BigDecimal.valueOf(120);

    /** 校验六项参数并计算每日计划摄入能量。 */
    public EnergyInResult calculate(EnergyInRequest request) {
        List<String> missingFields = missingFields(request);
        if (!missingFields.isEmpty()) {
            return EnergyInResult.missingFields(missingFields);
        }
        EnergyInResult invalid = validateRanges(request);
        if (invalid != null) {
            return invalid;
        }
        if (request.ageYears().compareTo(ADULT_AGE) < 0) {
            return EnergyInResult.failure("UNSUPPORTED_AGE_GROUP", "未成年人不适用当前成人能量规划公式");
        }
        BigDecimal bmr = calculateBmr(request);
        BigDecimal maintenance = rounded(bmr.multiply(request.activityLevel().factor()));
        BigDecimal adjustment = goalAdjustment(request.goal());
        if (request.goal() == EnergyGoal.FAT_LOSS) {
            adjustment = maintenance.multiply(FAT_LOSS_RATE).min(MAX_FAT_LOSS_ADJUSTMENT).negate();
        } else if (request.goal() == EnergyGoal.MUSCLE_GAIN) {
            adjustment = maintenance.multiply(MUSCLE_GAIN_RATE).min(MAX_MUSCLE_GAIN_ADJUSTMENT);
        }
        adjustment = rounded(adjustment);
        BigDecimal proposedTarget = rounded(maintenance.add(adjustment));
        BigDecimal target = proposedTarget.max(bmr);
        List<String> warnings = proposedTarget.compareTo(bmr) < 0
                ? List.of("计划摄入已截断到基础代谢估算值以上。", "结果为参考估算，不构成医疗建议。")
                : List.of("结果为参考估算，不构成医疗建议。");
        return EnergyInResult.success("MIFFLIN_ST_JEOR", bmr, request.activityLevel().factor(), maintenance,
                request.goal(), adjustment, target, warnings);
    }

    /** 一次性收集全部缺失参数，避免模型逐项追问。 */
    private List<String> missingFields(EnergyInRequest request) {
        if (request == null) {
            return List.of("sex", "ageYears", "heightCm", "weightKg", "activityLevel", "goal");
        }
        List<String> fields = new ArrayList<>();
        if (request.sex() == null) fields.add("sex");
        if (request.ageYears() == null) fields.add("ageYears");
        if (request.heightCm() == null) fields.add("heightCm");
        if (request.weightKg() == null) fields.add("weightKg");
        if (request.activityLevel() == null) fields.add("activityLevel");
        if (request.goal() == null) fields.add("goal");
        return List.copyOf(fields);
    }

    /** 校验年龄、身高和体重范围，防止无意义公式计算。 */
    private EnergyInResult validateRanges(EnergyInRequest request) {
        if (request.ageYears().compareTo(BigDecimal.ZERO) < 0 || request.ageYears().compareTo(MAX_AGE) > 0) {
            return EnergyInResult.failure("INVALID_AGE", "年龄必须在0至120岁之间");
        }
        if (request.heightCm().compareTo(BigDecimal.ZERO) <= 0 || request.heightCm().compareTo(BigDecimal.valueOf(300)) > 0) {
            return EnergyInResult.failure("INVALID_HEIGHT", "身高必须在0至300厘米之间");
        }
        if (request.weightKg().compareTo(BigDecimal.ZERO) <= 0 || request.weightKg().compareTo(BigDecimal.valueOf(500)) > 0) {
            return EnergyInResult.failure("INVALID_WEIGHT", "体重必须在0至500千克之间");
        }
        return null;
    }

    /** 成年人使用 Mifflin-St Jeor。 */
    private BigDecimal calculateBmr(EnergyInRequest request) {
        BigDecimal result = request.weightKg().multiply(BigDecimal.TEN)
                .add(request.heightCm().multiply(BigDecimal.valueOf(6.25)))
                .subtract(request.ageYears().multiply(BigDecimal.valueOf(5)));
        return rounded(result.add(request.sex() == BiologicalSex.MALE
                ? BigDecimal.valueOf(5)
                : BigDecimal.valueOf(-161)));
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
