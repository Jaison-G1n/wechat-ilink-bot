package com.example.ilinkbot.tools.health;

import com.example.ilinkbot.model.exercise.WorkoutPlan;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import com.example.ilinkbot.service.exercise.WorkoutPlanService;
import com.example.ilinkbot.service.user.BotUserResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class WorkoutPlanTool {

    public static final String NAME = "generate_workout_plan";

    private final WorkoutPlanService workoutPlanService;
    private final BotUserResolver botUserResolver;

    @Tool(name = NAME, description = "按热量、时间、器材、地点和强度约束生成参考运动计划。默认不保存；只有用户明确要求保存时savePlan才为true。")
    public WorkoutPlan generateWorkoutPlan(
            @ToolParam(description = "运动计划约束，不包含userId") WorkoutPlanRequest request,
            @ToolParam(required = false, description = "用户是否明确要求保存计划") Boolean savePlan,
            ToolContext context
    ) {
        WorkoutPlan candidate = workoutPlanService.generate(request);
        if (!candidate.success() || !Boolean.TRUE.equals(savePlan)) {
            return candidate;
        }
        try {
            return workoutPlanService.save(botUserResolver.requireDatabaseUserId(context), candidate);
        } catch (BotUserResolver.UserContextRequiredException exception) {
            return WorkoutPlan.failure("USER_CONTEXT_REQUIRED", exception.getMessage());
        } catch (RuntimeException exception) {
            log.warn("WorkoutPlanTool save failed exceptionType={}", exception.getClass().getSimpleName());
            return WorkoutPlan.failure("WORKOUT_PLAN_SAVE_FAILED", "运动计划保存失败");
        }
    }
}
