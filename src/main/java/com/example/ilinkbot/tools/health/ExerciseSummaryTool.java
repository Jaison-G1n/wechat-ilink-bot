package com.example.ilinkbot.tools.health;

import com.example.ilinkbot.model.exercise.ExerciseSummaryResult;
import com.example.ilinkbot.service.exercise.ExerciseSummaryService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ExerciseSummaryTool {

    public static final String NAME = "get_exercise_summary";

    private final ExerciseSummaryService exerciseSummaryService;
    private final BotUserResolver botUserResolver;

    @Tool(name = NAME, description = "查询当前用户当天已保存的计划运动和实际完成运动汇总。")
    public ExerciseSummaryResult getExerciseSummary(ToolContext context) {
        try {
            return exerciseSummaryService.getDailySummary(
                    botUserResolver.requireDatabaseUserId(context), LocalDate.now());
        } catch (BotUserResolver.UserContextRequiredException exception) {
            return ExerciseSummaryResult.failure("USER_CONTEXT_REQUIRED", exception.getMessage());
        } catch (RuntimeException exception) {
            log.warn("ExerciseSummaryTool failed exceptionType={}", exception.getClass().getSimpleName());
            return ExerciseSummaryResult.failure("SUMMARY_INTERNAL_ERROR", "exercise summary query failed");
        }
    }
}
