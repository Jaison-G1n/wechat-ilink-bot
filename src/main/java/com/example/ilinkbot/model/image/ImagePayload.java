package com.example.ilinkbot.model.image;

public record ImagePayload(
        byte[] bytes,
        String format,
        String mimeType,
        int width,
        int height,
        long size
) {
}
