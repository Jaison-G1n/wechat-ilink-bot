package com.example.ilinkbot.model.content.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** 发布草稿结果 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DraftResult(
    boolean success,
    Long draftId,
    Long dailyContentPlanId,
    String title,
    String body,
    List<String> topicTags,
    String coverCopy,
    String status,
    String platformType,
    String riskWarnings,
    String validationResult,
    String publishedUrl,
    String publishedAt,
    List<DraftMediaItem> mediaItems,
    String createdAt,
    String updatedAt,
    String errorCode,
    String errorMessage
) {
    public static DraftResult success(Long draftId, Long dailyContentPlanId, String title, String body,
            List<String> topicTags, String coverCopy, String status, String platformType,
            String riskWarnings, String validationResult, String publishedUrl, String publishedAt,
            List<DraftMediaItem> mediaItems, String createdAt, String updatedAt) {
        return new DraftResult(true, draftId, dailyContentPlanId, title, body, List.copyOf(topicTags),
                coverCopy, status, platformType, riskWarnings, validationResult, publishedUrl,
                publishedAt, mediaItems == null ? List.of() : List.copyOf(mediaItems),
                createdAt, updatedAt, null, null);
    }

    public static DraftResult failure(String errorCode, String errorMessage) {
        return new DraftResult(false, null, null, null, null, List.of(), null, null, null,
                null, null, null, null, List.of(), null, null, errorCode, errorMessage);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DraftMediaItem(
        long mediaId,
        String mediaUrl,
        String imagePrompt,
        String mediaType,
        int sortOrder
    ) {}
}
