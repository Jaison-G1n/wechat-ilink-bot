package com.example.ilinkbot.tools.health;

import com.example.ilinkbot.model.exercise.EnergyOutResult;
import com.example.ilinkbot.model.exercise.ExerciseEnergyEstimate;
import com.example.ilinkbot.model.exercise.UserHealthStatus;
import com.example.ilinkbot.service.exercise.EnergyOutService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class EnergyOutTool {

    public static final String NAME = "calculate_daily_energy_out";
    public static final String ESTIMATE_NAME = "estimate_exercise_energy";

    private final EnergyOutService energyOutService;

    @Tool(name = NAME, description = "根据完整健康档案和明确可用分钟数计算参考运动消耗范围。不得猜测缺失身体数据或时间。")
    public EnergyOutResult calculateDailyEnergyOut(
            @ToolParam(description = "健康档案，不包含userId") UserHealthStatus status,
            @ToolParam(description = "明确可用于运动的分钟数") Integer availableMinutes
    ) {
        EnergyOutResult result = energyOutService.calculate(status, availableMinutes);
        log.info("Tool completed name={} success={} errorCode={}", NAME, result.success(), result.errorCode());
        return result;
    }

    @Tool(name = ESTIMATE_NAME, description = "使用固定MET公式估算一项明确运动的参考消耗，不保存运动记录。")
    public ExerciseEnergyEstimate estimateExerciseEnergy(
            @ToolParam(description = "WALKING、RUNNING、CYCLING、SWIMMING或STRENGTH") String exerciseType,
            @ToolParam(description = "LOW、MODERATE或HIGH") String intensity,
            @ToolParam(description = "体重，单位kg") Double weightKg,
            @ToolParam(description = "时长，单位minutes") Integer durationMinutes
    ) {
        ExerciseEnergyEstimate result = energyOutService.estimate(
                exerciseType, intensity, weightKg, durationMinutes);
        log.info("Tool completed name={} success={} errorCode={}", ESTIMATE_NAME, result.success(), result.errorCode());
        return result;
    }
}
