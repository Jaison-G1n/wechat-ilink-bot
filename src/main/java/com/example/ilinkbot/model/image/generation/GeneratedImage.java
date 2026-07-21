package com.example.ilinkbot.model.image.generation;

public record GeneratedImage(
        byte[] bytes,
        String format,
        String mimeType,
        int width,
        int height,
        long size,
        String sourceUrl
) {
}
