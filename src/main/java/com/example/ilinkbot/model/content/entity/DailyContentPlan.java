package com.example.ilinkbot.model.content.entity;

/** 每日内容计划实体，对应 daily_content_plan 表 */
public record DailyContentPlan(
    long id,
    long weeklyPlanId,
    String planDate,
    String contentTitle,
    String contentBody,
    String topicTagsJson,
    String coverCopy,
    String imagePromptJson,
    String imageUrlsJson,
    String dishStepsJson,
    String nutritionDataJson,
    String workoutContent,
    String videoScript,
    String voiceScript,
    String storyboardJson,
    String riskWarnings,
    String suggestedPublishTime,
    String uniqueKey,
    String status,
    String generatedAt,
    String createdAt,
    String updatedAt
) {}
