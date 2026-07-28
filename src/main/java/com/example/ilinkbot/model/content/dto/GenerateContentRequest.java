package com.example.ilinkbot.model.content.dto;

import com.example.ilinkbot.model.content.enums.ContentCategory;

/** 生成每日内容请求 */
public record GenerateContentRequest(
    String ilinkUserId,
    long weeklyPlanId,
    String planDate,
    ContentCategory category,
    String uniqueKey
) {}
