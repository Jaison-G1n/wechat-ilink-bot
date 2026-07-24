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

    private static final BigDecimal MIN_ADULT_TARGET_KCAL = BigDecimal.valueOf(1000);
    private static final BigDecimal FAT_LOSS_ADJUSTMENT = BigDecimal.valueOf(-500);
    private static final BigDecimal WEIGHT_GAIN_ADJUSTMENT = BigDecimal.valueOf(300);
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
        BigDecimal bmr = calculateBmr(request);
        BigDecimal maintenance = rounded(bmr.multiply(request.activityLevel().factor()));
        if (request.ageYears().compareTo(ADULT_AGE) < 0) {
            return EnergyInResult.success("SCHOFIELD", bmr, request.activityLevel().factor(), maintenance,
                    request.goal(), BigDecimal.ZERO, maintenance,
                    List.of("未成年人仅提供维持能量估算，不提供固定减脂或增重能量计划。", "结果为估算值，不构成医疗建议。"));
        }
        BigDecimal adjustment = goalAdjustment(request.goal());
        BigDecimal target = rounded(maintenance.add(adjustment));
        if (target.compareTo(MIN_ADULT_TARGET_KCAL) < 0) {
            return EnergyInResult.failure("UNSAFE_TARGET_INTAKE", "成人计划摄入能量低于安全下限");
        }
        return EnergyInResult.success("MIFFLIN_ST_JEOR", bmr, request.activityLevel().factor(), maintenance,
                request.goal(), adjustment, target,
                List.of("结果为成年人日常能量需求估算值，不构成医疗或营养治疗建议。"));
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

    /** 成人使用 Mifflin-St Jeor，未成年人按性别和年龄段使用 Schofield。 */
    private BigDecimal calculateBmr(EnergyInRequest request) {
        if (request.ageYears().compareTo(ADULT_AGE) >= 0) {
            BigDecimal result = request.weightKg().multiply(BigDecimal.TEN)
                    .add(request.heightCm().multiply(BigDecimal.valueOf(6.25)))
                    .subtract(request.ageYears().multiply(BigDecimal.valueOf(5)));
            return rounded(result.add(request.sex() == BiologicalSex.MALE ? BigDecimal.valueOf(5) : BigDecimal.valueOf(-161)));
        }
        return rounded(schofieldBmr(request.sex(), request.ageYears(), request.weightKg()));
    }

    /** 使用 Schofield 体重公式估算0至17岁人群的基础代谢。 */
    private BigDecimal schofieldBmr(BiologicalSex sex, BigDecimal ageYears, BigDecimal weightKg) {
        if (sex == BiologicalSex.MALE) {
            if (ageYears.compareTo(BigDecimal.valueOf(3)) < 0) return weightKg.multiply(BigDecimal.valueOf(59.512)).subtract(BigDecimal.valueOf(30.4));
            if (ageYears.compareTo(BigDecimal.TEN) < 0) return weightKg.multiply(BigDecimal.valueOf(22.706)).add(BigDecimal.valueOf(504.3));
            return weightKg.multiply(BigDecimal.valueOf(17.686)).add(BigDecimal.valueOf(658.2));
        }
        if (ageYears.compareTo(BigDecimal.valueOf(3)) < 0) return weightKg.multiply(BigDecimal.valueOf(58.317)).subtract(BigDecimal.valueOf(31.1));
        if (ageYears.compareTo(BigDecimal.TEN) < 0) return weightKg.multiply(BigDecimal.valueOf(20.315)).add(BigDecimal.valueOf(485.9));
        return weightKg.multiply(BigDecimal.valueOf(13.384)).add(BigDecimal.valueOf(692.6));
    }

    /** 将成人目标映射为固定能量调整量。 */
    private BigDecimal goalAdjustment(EnergyGoal goal) {
        return switch (goal) {
            case MAINTAIN -> BigDecimal.ZERO;
            case FAT_LOSS -> FAT_LOSS_ADJUSTMENT;
            case WEIGHT_GAIN -> WEIGHT_GAIN_ADJUSTMENT;
        };
    }

    /** 将展示给模型的热量统一四舍五入到整数。 */
    private BigDecimal rounded(BigDecimal value) {
        return value.setScale(0, RoundingMode.HALF_UP);
    }
}
