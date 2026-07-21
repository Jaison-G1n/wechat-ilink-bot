package com.example.ilinkbot.model.image.generation;

public record ImageGenerationSubmitResult(
        boolean success,
        String taskId,
        String taskStatus,
        String requestId,
        String errorCode,
        String errorMessage
) {

    public static ImageGenerationSubmitResult success(String taskId, String taskStatus, String requestId) {
        return new ImageGenerationSubmitResult(true, taskId, taskStatus, requestId, null, null);
    }

    public static ImageGenerationSubmitResult failure(String errorCode, String errorMessage, String requestId) {
        return new ImageGenerationSubmitResult(false, null, null, requestId, errorCode, errorMessage);
    }
}
