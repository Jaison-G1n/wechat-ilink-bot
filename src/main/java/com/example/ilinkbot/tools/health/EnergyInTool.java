package com.example.ilinkbot.tools.health;

import com.example.ilinkbot.model.energy.ActivityLevel;
import com.example.ilinkbot.model.energy.BiologicalSex;
import com.example.ilinkbot.model.energy.EnergyGoal;
import com.example.ilinkbot.model.energy.EnergyInRequest;
import com.example.ilinkbot.model.energy.EnergyInResult;
import com.example.ilinkbot.service.energy.EnergyInService;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 暴露给 Spring AI 的每日计划摄入能量估算工具。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EnergyInTool {

    public static final String NAME = "calculate_daily_energy_intake";
    private final EnergyInService energyInService;

    /** 严格使用六项身体与目标参数估算每日计划摄入能量。 */
    @Tool(name = NAME, description = """
            根据性别、年龄、身高、体重、活动等级和目标，计算每日维持或计划摄入能量。
            用户询问每日热量、维持热量、减脂热量或增重热量时必须调用此工具，禁止自行估算或补全参数。
            参数缺失时工具会返回全部缺失字段，必须一次性追问；sex仅可为MALE或FEMALE，activityLevel仅可为SEDENTARY、LIGHTLY_ACTIVE、MODERATELY_ACTIVE、VERY_ACTIVE、EXTRA_ACTIVE，goal仅可为MAINTENANCE、FAT_LOSS、MUSCLE_GAIN。
            未成年人返回UNSUPPORTED_AGE_GROUP。本工具只提供参考估算，不用于医疗诊断。
            """)
    public EnergyInResult calculateDailyEnergyIntake(
            @ToolParam(required = false, description = "生理性别：MALE或FEMALE") BiologicalSex sex,
            @ToolParam(required = false, description = "年龄，单位为年；允许小数，例如0.5表示6个月") BigDecimal ageYears,
            @ToolParam(required = false, description = "身高，单位厘米") BigDecimal heightCm,
            @ToolParam(required = false, description = "体重，单位千克") BigDecimal weightKg,
            @ToolParam(required = false, description = "活动等级：SEDENTARY、LIGHTLY_ACTIVE、MODERATELY_ACTIVE、VERY_ACTIVE或EXTRA_ACTIVE") ActivityLevel activityLevel,
            @ToolParam(required = false, description = "目标：MAINTENANCE、FAT_LOSS或MUSCLE_GAIN") EnergyGoal goal
    ) {
        EnergyInResult result;
        try {
            result = energyInService.calculate(new EnergyInRequest(sex, ageYears, heightCm, weightKg, activityLevel, goal));
        } catch (RuntimeException exception) {
            log.warn("Energy intake tool execution failed exceptionType={}", exception.getClass().getSimpleName());
            result = EnergyInResult.failure("ENERGY_IN_INTERNAL_ERROR", "每日能量计算失败");
        }
        log.info("Spring AI energy intake tool completed success={} errorCode={}", result.success(),
                StringUtils.hasText(result.errorCode()) ? result.errorCode() : "none");
        return result;
    }
}
