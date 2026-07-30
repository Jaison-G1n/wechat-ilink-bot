package com.example.ilinkbot.model.analytics.dto;

/**
 * 帖子表现指标（百分率）
 * @param likeRate 点赞率(%)
 * @param collectRate 收藏率(%)
 * @param commentRate 评论率(%)
 * @param shareRate 分享率(%)
 * @param followerGrowthRate 涨粉率(%)
 */
public record PerformanceMetrics(
    double likeRate,
    double collectRate,
    double commentRate,
    double shareRate,
    double followerGrowthRate
) {}
