package com.example.ilinkbot.service.energy;

import com.example.ilinkbot.model.energy.EnergyInRequest;
import com.example.ilinkbot.model.energy.EnergyInResult;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/** 按年龄段公式估算基础代谢、维持能量和成人每日计划摄入能量。 */
@Service
public class EnergyInService {

    private static final BigDecimal ADULT_AGE = BigDecimal.valueOf(18);
    private static final BigDecimal MAX_AGE = BigDecimal.valueOf(120);

    private final HealthEnergyCalculator calculator;

    public EnergyInService(HealthEnergyCalculator calculator) {
        this.calculator = calculator;
    }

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
        HealthEnergyCalculator.EnergyTargets targets = calculator.calculateTargets(
                request.sex(), request.weightKg(), request.heightCm(), request.ageYears(),
                request.activityLevel(), request.goal());
        List<String> warnings = targets.proposedTarget().compareTo(targets.bmr()) < 0
                ? List.of("计划摄入已截断到基础代谢估算值以上。", "结果为参考估算，不构成医疗建议。")
                : List.of("结果为参考估算，不构成医疗建议。");
        return EnergyInResult.success("MIFFLIN_ST_JEOR", targets.bmr(), targets.activityFactor(), targets.maintenance(),
                request.goal(), targets.adjustment(), targets.target(), warnings);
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

}
