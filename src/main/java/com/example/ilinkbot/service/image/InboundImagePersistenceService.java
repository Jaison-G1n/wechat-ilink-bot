package com.example.ilinkbot.service.image;

import com.example.ilinkbot.bot.message.InboundMessageContext;
import com.example.ilinkbot.db.enums.MediaType;
import com.example.ilinkbot.db.service.MediaMetadataPersistenceService;
import com.example.ilinkbot.model.image.ImagePayload;
import com.example.ilinkbot.storage.MediaStorageRequest;
import com.example.ilinkbot.storage.MediaStorageService;
import com.example.ilinkbot.storage.StoredMedia;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class InboundImagePersistenceService {
    private final MediaStorageService mediaStorageService;
    private final MediaMetadataPersistenceService mediaMetadataPersistenceService;

    public Optional<String> persist(InboundMessageContext context, ImagePayload payload) {
        if (context == null || context.inboundMessageId() == null || payload == null) {
            return Optional.empty();
        }

        StoredMedia stored;
        try {
            stored = mediaStorageService.store(new MediaStorageRequest(payload.bytes(), MediaType.IMAGE, payload.mimeType(), Instant.now()));
        } catch (RuntimeException e) {
            log.warn("Inbound image storage failed persistenceUnavailable=false storageSucceeded=false user={}", mask(context.userId()));
            return Optional.empty();
        }
        try {
            mediaMetadataPersistenceService.saveStoredImage(context.inboundMessageId(), stored, Instant.now().plusSeconds(7 * 24 * 3600));
            return Optional.of(stored.relativeStoragePath());
        } catch (RuntimeException e) {
            log.warn("Inbound image metadata save failed; compensating file deletion user={}", mask(context.userId()));
            try {
                mediaStorageService.delete(stored.relativeStoragePath());
            } catch (RuntimeException deleteFailure) {
                log.warn("Inbound image compensation deletion failed");
            }
            return Optional.empty();
        }
    }

    private String mask(String userId) {
        return userId == null ? "unknown" : Integer.toHexString(userId.hashCode());
    }
}
