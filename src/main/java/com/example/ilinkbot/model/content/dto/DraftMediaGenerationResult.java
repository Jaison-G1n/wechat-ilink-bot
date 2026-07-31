package com.example.ilinkbot.model.content.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** 草稿图片自动生成任务的状态与结果。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DraftMediaGenerationResult(
        boolean success,
        String state,
        Long draftId,
        int requestedCount,
        int generatedCount,
        List<String> errors,
        DraftResult draft,
        String errorCode,
        String errorMessage
) {

    public DraftMediaGenerationResult {
        errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public static DraftMediaGenerationResult queued(long draftId, int requestedCount, DraftResult draft) {
        return new DraftMediaGenerationResult(
                true, "QUEUED", draftId, requestedCount, 0, List.of(), draft, null, null);
    }

    public static DraftMediaGenerationResult completed(
            long draftId, int requestedCount, int generatedCount, DraftResult draft) {
        return new DraftMediaGenerationResult(
                true, "COMPLETED", draftId, requestedCount, generatedCount, List.of(), draft, null, null);
    }

    public static DraftMediaGenerationResult alreadyCompleted(long draftId, int mediaCount, DraftResult draft) {
        return new DraftMediaGenerationResult(
                true, "ALREADY_COMPLETED", draftId, mediaCount, mediaCount, List.of(), draft, null, null);
    }

    public static DraftMediaGenerationResult failed(
            long draftId, int requestedCount, int generatedCount, List<String> errors, DraftResult draft) {
        return new DraftMediaGenerationResult(
                false, "FAILED", draftId, requestedCount, generatedCount, errors, draft,
                "DRAFT_MEDIA_GENERATION_FAILED", "one or more draft images failed to generate");
    }

    public static DraftMediaGenerationResult failure(String errorCode, String errorMessage) {
        return new DraftMediaGenerationResult(
                false, "REJECTED", null, 0, 0, List.of(), null, errorCode, errorMessage);
    }
}
