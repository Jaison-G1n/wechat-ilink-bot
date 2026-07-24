package com.example.ilinkbot.tool;

import com.example.ilinkbot.model.exercise.EnergyOutResult;
import com.example.ilinkbot.model.exercise.UserHealthStatus;
import com.example.ilinkbot.service.exercise.ExerciseAiService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import com.example.ilinkbot.service.chat.ToolExecutionRecorder;

@Slf4j
@Component
@RequiredArgsConstructor
public class EnergyOutTool {

    public static final String NAME = "calculate_daily_energy_out";

    private final ExerciseAiService exerciseAiService;
    private final ToolExecutionRecorder recorder;

    @Tool(
        name = NAME,
        description = "根据用户健康状态计算每日运动消耗目标（千卡）。" +
                      "如果缺少年龄、性别、身高、体重、活动水平和目标信息，应" +
                      "先调用 get_user_health_profile 获取用户信息再调用本工具。" +
                      "不要在缺少数据时自行猜测用户身体数据。"
    )
    public EnergyOutResult calculateDailyEnergyOut(
            @ToolParam(description = "用户的健康状态信息，包含年龄、性别、身高、体重、活动水平和目标")
            UserHealthStatus status
    ) {
        EnergyOutResult result;
        long startMs = System.currentTimeMillis();
        log.info("Tool start name={}");
        try {
            recorder.recordStart(NAME);
            result = exerciseAiService.calculateEnergy(status);
        } catch (RuntimeException exception) {
            log.warn("EnergyOutTool execution failed exceptionType={}", exception.getClass().getSimpleName());
            log.debug("EnergyOutTool execution failure detail", exception);
            result = EnergyOutResult.failure("ENERGY_OUT_INTERNAL_ERROR", "energy out calculation failed");
        }
        long elapsedMs = System.currentTimeMillis() - startMs;
        log.info("Tool completed name={} elapsedMs={} success={}", NAME, elapsedMs, result.success());
        recorder.recordEnd(NAME, elapsedMs);
        return result;
    }
}
