package com.example.ilinkbot.model.image;

public record VisionAnalysisResult(
        boolean success,
        String content,
        String errorCode,
        String message
) {

    public static VisionAnalysisResult success(String content) {
        return new VisionAnalysisResult(true, content, null, null);
    }

    public static VisionAnalysisResult failure(String errorCode, String message) {
        return new VisionAnalysisResult(false, null, errorCode, message);
    }
}
