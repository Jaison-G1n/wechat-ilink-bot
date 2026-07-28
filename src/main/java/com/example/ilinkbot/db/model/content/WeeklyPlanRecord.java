package com.example.ilinkbot.db.model.content;

import java.time.OffsetDateTime;

public record WeeklyPlanRecord(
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
    OffsetDateTime generatedAt,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt
) {}
