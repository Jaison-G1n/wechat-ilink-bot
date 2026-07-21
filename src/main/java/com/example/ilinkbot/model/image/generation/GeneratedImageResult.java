package com.example.ilinkbot.model.image.generation;

public record GeneratedImageResult(
        boolean success,
        GeneratedImage image,
        String errorCode,
        String errorMessage
) {

    public static GeneratedImageResult success(GeneratedImage image) {
        return new GeneratedImageResult(true, image, null, null);
    }

    public static GeneratedImageResult failure(String errorCode, String errorMessage) {
        return new GeneratedImageResult(false, null, errorCode, errorMessage);
    }
}
