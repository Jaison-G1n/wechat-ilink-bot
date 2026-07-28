package com.example.ilinkbot.model.content.entity;

/** 发布草稿配套媒体实体，对应 publish_media 表 */
public record PublishMedia(
    long id,
    long draftId,
    String mediaUrl,
    String imagePrompt,
    String mediaType,
    int sortOrder,
    String createdAt
) {}
