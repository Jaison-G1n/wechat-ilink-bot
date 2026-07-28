package com.example.ilinkbot.model.content.entity;

/** 发布草稿实体，对应 publish_draft 表 */
public record PublishDraft(
    long id,
    long userId,
    Long dailyContentPlanId,
    String title,
    String body,
    String topicTagsJson,
    String coverCopy,
    String status,
    String platformType,
    String uniqueKey,
    String source,
    String riskWarnings,
    String validationResult,
    String publishedUrl,
    String publishedAt,
    String createdAt,
    String updatedAt
) {}
