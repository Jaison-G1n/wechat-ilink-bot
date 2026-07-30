package com.example.ilinkbot.model.analytics.dto;

import jakarta.validation.constraints.Min;

public record MetricsRequest(
    @Min(0) int viewCount,
    @Min(0) int likeCount,
    @Min(0) int collectCount,
    @Min(0) int commentCount,
    @Min(0) int shareCount,
    @Min(0) int followerGrowth
) {}
