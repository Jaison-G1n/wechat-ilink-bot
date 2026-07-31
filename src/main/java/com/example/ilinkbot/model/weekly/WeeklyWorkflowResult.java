package com.example.ilinkbot.model.weekly;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;

/** 周菜单准备、确认和发布任务的结构化返回值，最终话术由模型生成。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WeeklyWorkflowResult(
        boolean success,
        String operation,
        String status,
        Long taskId,
        Long weeklyPlanId,
        String planWeekStart,
        BigDecimal targetDailyCalories,
        BigDecimal estimatedGroceryTotal,
        BigDecimal budget,
        boolean withinBudget,
        int dayCount,
        List<WeeklyDaySummary> days,
        List<Long> draftIds,
        List<String> missingFields,
        String errorCode,
        String errorMessage
) {
    public WeeklyWorkflowResult {
        days = days == null ? List.of() : List.copyOf(days);
        draftIds = draftIds == null ? List.of() : List.copyOf(draftIds);
        missingFields = missingFields == null ? List.of() : List.copyOf(missingFields);
    }

    public static WeeklyWorkflowResult failure(String operation, String code, String message,
            List<String> missingFields) {
        return new WeeklyWorkflowResult(false, operation, "FAILED", null, null, null, null,
                null, null, false, 0, List.of(), List.of(), missingFields, code, message);
    }

    public record WeeklyDaySummary(String date, List<String> dishes, BigDecimal calories) {
        public WeeklyDaySummary {
            dishes = dishes == null ? List.of() : List.copyOf(dishes);
        }
    }
}
