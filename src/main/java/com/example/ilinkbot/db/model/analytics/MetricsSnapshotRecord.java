package com.example.ilinkbot.db.model.analytics;

import java.time.OffsetDateTime;

public record MetricsSnapshotRecord(
    long id,
    long userId,
    long postId,
    int viewCount,
    int likeCount,
    int collectCount,
    int commentCount,
    int shareCount,
    int followerGrowth,
    OffsetDateTime snapshotTime,
    String uniqueKey,
    OffsetDateTime createdAt
) {}
