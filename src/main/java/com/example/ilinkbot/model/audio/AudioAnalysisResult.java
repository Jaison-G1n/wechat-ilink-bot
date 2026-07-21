package com.example.ilinkbot.model.audio;

public record AudioAnalysisResult(
        boolean success,
        String content,
        String errorCode,
        String message
) {

    public static AudioAnalysisResult success(String content) {
        return new AudioAnalysisResult(true, content, null, null);
    }

    public static AudioAnalysisResult failure(String errorCode, String message) {
        return new AudioAnalysisResult(false, null, errorCode, message);
    }
}
