package com.example.ilinkbot.db.model.analytics;

import java.time.OffsetDateTime;

public record ContentPerformanceReviewRecord(
    long id,
    Long postId,
    long userId,
    String reviewPeriodStart,
    String reviewPeriodEnd,
    int totalPosts,
    int avgViews,
    int avgLikes,
    int avgCollects,
    int avgComments,
    String topTopicsJson,
    String improvementSuggestions,
    String reviewSummary,
    String uniqueKey,
    OffsetDateTime createdAt
) {}
