package com.example.ilinkbot.model.content.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** 每日内容计划结果 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DailyContentResult(
    boolean success,
    Long planId,
    Long weeklyPlanId,
    String planDate,
    String contentTitle,
    String contentBody,
    List<String> topicTags,
    String coverCopy,
    List<String> imagePrompts,
    List<String> imageUrls,
    String dishStepsJson,
    String nutritionDataJson,
    String ingredientsJson,
    String workoutContent,
    String videoScript,
    String voiceScript,
    String riskWarnings,
    String suggestedPublishTime,
    String status,
    String generatedAt,
    List<String> warnings,
    String errorCode,
    String errorMessage
) {
    public static DailyContentResult success(Long planId, Long weeklyPlanId, String planDate,
            String contentTitle, String contentBody, List<String> topicTags, String coverCopy,
            List<String> imagePrompts, List<String> imageUrls, String dishStepsJson,
            String nutritionDataJson, String ingredientsJson, String workoutContent, String videoScript, String voiceScript,
            String riskWarnings, String suggestedPublishTime, String status, String generatedAt,
            List<String> warnings) {
        return new DailyContentResult(true, planId, weeklyPlanId, planDate, contentTitle, contentBody,
                List.copyOf(topicTags), coverCopy, List.copyOf(imagePrompts), List.copyOf(imageUrls),
                dishStepsJson, nutritionDataJson, ingredientsJson, workoutContent, videoScript, voiceScript,
                riskWarnings, suggestedPublishTime, status, generatedAt, List.copyOf(warnings),
                null, null);
    }

    public static DailyContentResult failure(String errorCode, String errorMessage) {
        return new DailyContentResult(false, null, null, null, null, null, List.of(), null,
                List.of(), List.of(), null, null, null, null, null, null, null, null, null, null,
                List.of(), errorCode, errorMessage);
    }
}
