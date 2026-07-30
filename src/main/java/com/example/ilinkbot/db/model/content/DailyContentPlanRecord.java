package com.example.ilinkbot.db.model.content;

import java.time.OffsetDateTime;

public record DailyContentPlanRecord(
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
    OffsetDateTime generatedAt,
    OffsetDateTime createdAt,
    OffsetDateTime updatedAt,
    String ingredientsJson
) {}
