package com.example.ilinkbot.tool;

import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.model.exercise.WorkoutPlan;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import com.example.ilinkbot.service.exercise.WorkoutPlanService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import com.example.ilinkbot.service.chat.ToolExecutionRecorder;

@Slf4j
@Component
@RequiredArgsConstructor
public class WorkoutPlanTool {

    public static final String NAME = "generate_workout_plan";
    private static final String USER_ID_CONTEXT_KEY = "userId";

    private final WorkoutPlanService workoutPlanService;
    private final BotUserPersistenceService botUserPersistenceService;
    private final ToolExecutionRecorder recorder;

    @Tool(
        name = NAME,
        description = "根据目标运动消耗能量（千卡），生成包含运动类型、时长、强度和预估消耗的运动方案。" +
                      "必须基于 calculate_daily_energy_out 返回的目标消耗值生成计划，" +
                      "不应自行估算运动消耗目标。" +
                      "支持的运动类型：RUNNING（跑步）、WALKING（散步）、CYCLING（骑行）、" +
                      "SWIMMING（游泳）、STRENGTH（力量训练）。"
    )
    public WorkoutPlan generateWorkoutPlan(
            @ToolParam(description = "运动方案生成请求，包含目标热量、体重、目标和运动偏好")
            WorkoutPlanRequest request,
            ToolContext toolContext
    ) {
        long startMs = System.currentTimeMillis();
        log.info("Tool start name={}", NAME);
        recorder.recordStart(NAME);

        if (request == null) {
            WorkoutPlan r = WorkoutPlan.failure("INVALID_REQUEST", "request is required");
            log.info("Tool completed name={} elapsedMs={} success={}", NAME, 0, false);
            recorder.recordEnd(NAME, 0);
            return r;
        }

        try {
            String userIdStr = resolveUserId(toolContext);
            if (userIdStr == null) {
                WorkoutPlan r = WorkoutPlan.failure("INVALID_USER_CONTEXT", "user context is required");
                log.info("Tool completed name={} elapsedMs={} success={}", NAME, 0, false);
                recorder.recordEnd(NAME, 0);
                return r;
            }
            long numericUserId = botUserPersistenceService.findOrCreate(userIdStr).id();
            request.setUserId(numericUserId);
            recorder.record(NAME);
        } catch (RuntimeException exception) {
            log.warn("WorkoutPlanTool user resolution failed exceptionType={}", exception.getClass().getSimpleName());
            return WorkoutPlan.failure("USER_RESOLUTION_ERROR", "failed to resolve user identity");
        }

        WorkoutPlan result;
        try {
            result = workoutPlanService.generate(request);
        } catch (RuntimeException exception) {
            log.warn("WorkoutPlanTool execution failed exceptionType={}", exception.getClass().getSimpleName());
            log.debug("WorkoutPlanTool execution failure detail", exception);
            result = WorkoutPlan.failure("WORKOUT_PLAN_INTERNAL_ERROR", "workout plan generation failed");
        }
        long elapsedMs = System.currentTimeMillis() - startMs;
        log.info("Tool completed name={} elapsedMs={} success={}", NAME, elapsedMs, result.success());
        recorder.recordEnd(NAME, elapsedMs);
        return result;
    }

    private String resolveUserId(ToolContext toolContext) {
        if (toolContext == null || toolContext.getContext() == null) {
            return null;
        }
        Object value = toolContext.getContext().get(USER_ID_CONTEXT_KEY);
        return value == null ? null : value.toString();
    }
}
