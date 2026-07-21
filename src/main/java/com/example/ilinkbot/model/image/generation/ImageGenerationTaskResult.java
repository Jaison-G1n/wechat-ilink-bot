package com.example.ilinkbot.model.image.generation;

import java.util.List;

public record ImageGenerationTaskResult(
        boolean success,
        String taskId,
        String taskStatus,
        List<String> imageUrls,
        String requestId,
        String errorCode,
        String errorMessage
) {

    public static ImageGenerationTaskResult success(String taskId, String taskStatus, List<String> imageUrls, String requestId) {
        return new ImageGenerationTaskResult(true, taskId, taskStatus, imageUrls, requestId, null, null);
    }

    public static ImageGenerationTaskResult failure(
            String taskId,
            String taskStatus,
            String errorCode,
            String errorMessage,
            String requestId
    ) {
        return new ImageGenerationTaskResult(false, taskId, taskStatus, List.of(), requestId, errorCode, errorMessage);
    }
}
