package com.example.ilinkbot.model.content.entity;

/** 周计划实体，对应 weekly_plan 表 */
public record WeeklyPlan(
    long id,
    long userId,
    String planWeekStart,
    String dietPlanJson,
    String workoutPlanJson,
    String topicListJson,
    String shoppingListJson,
    String contentStrategy,
    Long executionReviewId,
    String uniqueKey,
    String generatedAt,
    String createdAt,
    String updatedAt
) {}
