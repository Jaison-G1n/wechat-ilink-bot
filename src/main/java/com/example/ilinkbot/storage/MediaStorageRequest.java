package com.example.ilinkbot.storage;

import com.example.ilinkbot.db.enums.MediaType;
import java.time.Instant;

public record MediaStorageRequest(byte[] bytes, MediaType mediaType, String declaredMimeType, Instant createdAt) {
}
