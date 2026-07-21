package com.example.ilinkbot.model.audio;

public record AudioPayload(
        byte[] bytes,
        String format,
        String mimeType,
        int durationMs,
        int sampleRate,
        long size
) {
}
