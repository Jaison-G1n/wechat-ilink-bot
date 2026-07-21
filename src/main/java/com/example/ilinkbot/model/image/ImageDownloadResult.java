package com.example.ilinkbot.model.image;

public record ImageDownloadResult(
        boolean success,
        String format,
        int width,
        int height,
        long size,
        String message,
        ImagePayload payload
) {

    public ImageDownloadResult(
            boolean success,
            String format,
            int width,
            int height,
            long size,
            String message
    ) {
        this(success, format, width, height, size, message, null);
    }
}
