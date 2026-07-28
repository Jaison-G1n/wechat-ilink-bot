package com.example.ilinkbot.model.content.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** 周计划结果 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WeeklyPlanResult(
    boolean success,
    Long planId,
    String planWeekStart,
    String dietPlanJson,
    String workoutPlanJson,
    List<String> topicList,
    String shoppingListJson,
    String contentStrategy,
    Integer dailyContentCount,
    String generatedAt,
    List<String> warnings,
    String errorCode,
    String errorMessage
) {
    public static WeeklyPlanResult success(Long planId, String planWeekStart, String dietPlanJson,
            String workoutPlanJson, List<String> topicList, String shoppingListJson,
            String contentStrategy, Integer dailyContentCount, String generatedAt, List<String> warnings) {
        return new WeeklyPlanResult(true, planId, planWeekStart, dietPlanJson, workoutPlanJson,
                List.copyOf(topicList), shoppingListJson, contentStrategy, dailyContentCount,
                generatedAt, List.copyOf(warnings), null, null);
    }

    public static WeeklyPlanResult failure(String errorCode, String errorMessage) {
        return new WeeklyPlanResult(false, null, null, null, null, List.of(), null, null,
                null, null, List.of(), errorCode, errorMessage);
    }
}
