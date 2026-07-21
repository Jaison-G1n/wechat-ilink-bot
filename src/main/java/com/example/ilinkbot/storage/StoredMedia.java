package com.example.ilinkbot.storage;

public record StoredMedia(String relativeStoragePath, String mimeType, String extension, long sizeBytes, String sha256, Integer width, Integer height) {
}
