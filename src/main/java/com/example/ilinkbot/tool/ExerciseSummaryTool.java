package com.example.ilinkbot.tool;

import com.example.ilinkbot.db.model.ExerciseEnergyLedgerRecord;
import com.example.ilinkbot.db.repository.ExerciseEnergyLedgerRepository;
import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.model.exercise.ExerciseSummaryResult;
import com.example.ilinkbot.service.chat.ToolExecutionRecorder;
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
    private static final String USER_ID_CONTEXT_KEY = "userId";

    private final ExerciseEnergyLedgerRepository ledgerRepository;
    private final BotUserPersistenceService botUserPersistenceService;
    private final ToolExecutionRecorder recorder;

    @Tool(
        name = NAME,
        description = "查询用户当天运动计划、实际运动消耗和完成情况。" +
                      "当用户询问运动完成情况、今天消耗多少、还差多少运动时调用本工具。"
    )
    public ExerciseSummaryResult getExerciseSummary(ToolContext toolContext) {
        long startMs = System.currentTimeMillis();
        log.info("Tool start name={}", NAME);
        recorder.recordStart(NAME);

        try {
            String userIdStr = resolveUserId(toolContext);
            if (userIdStr == null) {
                return ExerciseSummaryResult.failure("USER_NOT_FOUND", "user context is required");
            }
            long numericUserId = botUserPersistenceService.findOrCreate(userIdStr).id();
            String today = LocalDate.now().toString();

            ExerciseEnergyLedgerRepository.EnergySummary summary =
                    ledgerRepository.sumByUserIdAndDate(numericUserId, today);

            double planned = summary.plannedCalories();
            double actual = summary.actualCalories();
            double diff = actual - planned;
            double rate = planned > 0 ? Math.round(actual / planned * 1000.0) / 10.0 : 0.0;

            log.info("Tool result success=true planned={} actual={}", planned, actual);
            long elapsedMs = System.currentTimeMillis() - startMs;
            log.info("Tool completed name={} elapsedMs={} success={}", NAME, elapsedMs, true);
            recorder.recordEnd(NAME, elapsedMs);
            return ExerciseSummaryResult.success(numericUserId, today, planned, actual, diff, rate);

        } catch (RuntimeException exception) {
            log.warn("ExerciseSummaryTool execution failed exceptionType={}",
                    exception.getClass().getSimpleName());
            log.debug("ExerciseSummaryTool execution failure detail", exception);
            long elapsedMs = System.currentTimeMillis() - startMs;
            log.info("Tool completed name={} elapsedMs={} success={}", NAME, elapsedMs, false);
            recorder.recordEnd(NAME, elapsedMs);
            return ExerciseSummaryResult.failure("SUMMARY_INTERNAL_ERROR", "exercise summary query failed");
        }
    }

    private String resolveUserId(ToolContext toolContext) {
        if (toolContext == null || toolContext.getContext() == null) {
            return null;
        }
        Object value = toolContext.getContext().get(USER_ID_CONTEXT_KEY);
        return value == null ? null : value.toString();
    }
}
