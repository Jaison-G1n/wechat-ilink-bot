package com.example.ilinkbot.model.energy;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;

/** EnergyInTool 返回的结构化每日能量估算结果，不包含聊天话术。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record EnergyInResult(
        boolean success,
        String formula,
        BigDecimal bmrKcal,
        BigDecimal activityFactor,
        BigDecimal maintenanceKcal,
        EnergyGoal goal,
        BigDecimal goalAdjustmentKcal,
        BigDecimal targetIntakeKcal,
        List<String> missingFields,
        List<String> warnings,
        String errorCode,
        String errorMessage
) {

    /** 创建成功的能量估算结果。 */
    public static EnergyInResult success(String formula, BigDecimal bmrKcal, BigDecimal activityFactor,
            BigDecimal maintenanceKcal, EnergyGoal goal, BigDecimal goalAdjustmentKcal,
            BigDecimal targetIntakeKcal, List<String> warnings) {
        return new EnergyInResult(true, formula, bmrKcal, activityFactor, maintenanceKcal, goal,
                goalAdjustmentKcal, targetIntakeKcal, List.of(), List.copyOf(warnings), null, null);
    }

    /** 创建需要模型一次性追问的缺失参数结果。 */
    public static EnergyInResult missingFields(List<String> missingFields) {
        return new EnergyInResult(false, null, null, null, null, null, null, null,
                List.copyOf(missingFields), List.of(), "MISSING_REQUIRED_FIELDS", "缺少每日能量估算参数");
    }

    /** 创建结构化失败结果。 */
    public static EnergyInResult failure(String errorCode, String errorMessage) {
        return new EnergyInResult(false, null, null, null, null, null, null, null,
                List.of(), List.of(), errorCode, errorMessage);
    }
}
