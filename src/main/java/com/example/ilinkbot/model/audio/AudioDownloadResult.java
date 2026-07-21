package com.example.ilinkbot.model.audio;

public record AudioDownloadResult(
        boolean success,
        String message,
        AudioPayload payload
) {

    public static AudioDownloadResult success(AudioPayload payload) {
        return new AudioDownloadResult(true, "语音下载成功", payload);
    }

    public static AudioDownloadResult failure(String message) {
        return new AudioDownloadResult(false, message, null);
    }
}
