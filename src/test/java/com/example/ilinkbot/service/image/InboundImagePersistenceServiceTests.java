package com.example.ilinkbot.service.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.bot.message.InboundMessageContext;
import com.example.ilinkbot.db.service.MediaMetadataPersistenceService;
import com.example.ilinkbot.model.image.ImagePayload;
import com.example.ilinkbot.storage.MediaStorageRequest;
import com.example.ilinkbot.storage.MediaStorageService;
import com.example.ilinkbot.storage.StoredMedia;
import org.junit.jupiter.api.Test;

class InboundImagePersistenceServiceTests {

    @Test
    void successfulPersistenceReturnsRelativeStoragePath() {
        MediaStorageService storageService = mock(MediaStorageService.class);
        MediaMetadataPersistenceService metadataService = mock(MediaMetadataPersistenceService.class);
        StoredMedia stored = storedMedia();
        when(storageService.store(any(MediaStorageRequest.class))).thenReturn(stored);
        InboundImagePersistenceService service = new InboundImagePersistenceService(storageService, metadataService);

        var path = service.persist(context(1L), payload());

        assertThat(path).contains("2026-07-22/image/test.png");
        verify(metadataService).saveStoredImage(eq(1L), eq(stored), any());
    }

    @Test
    void metadataFailureDeletesStoredFileAndReturnsEmpty() {
        MediaStorageService storageService = mock(MediaStorageService.class);
        MediaMetadataPersistenceService metadataService = mock(MediaMetadataPersistenceService.class);
        StoredMedia stored = storedMedia();
        when(storageService.store(any(MediaStorageRequest.class))).thenReturn(stored);
        doThrow(new IllegalStateException("database unavailable"))
                .when(metadataService).saveStoredImage(eq(1L), eq(stored), any());
        InboundImagePersistenceService service = new InboundImagePersistenceService(storageService, metadataService);

        var path = service.persist(context(1L), payload());

        assertThat(path).isEmpty();
        verify(storageService).delete("2026-07-22/image/test.png");
    }

    @Test
    void missingInboundMessageIdDoesNotStoreImage() {
        MediaStorageService storageService = mock(MediaStorageService.class);
        MediaMetadataPersistenceService metadataService = mock(MediaMetadataPersistenceService.class);
        InboundImagePersistenceService service = new InboundImagePersistenceService(storageService, metadataService);

        assertThat(service.persist(context(null), payload())).isEmpty();
        verify(storageService, never()).store(any());
    }

    private InboundMessageContext context(Long messageId) {
        return new InboundMessageContext("user-1", "message-1", messageId, "turn-1", "context-1");
    }

    private ImagePayload payload() {
        return new ImagePayload(new byte[]{1, 2, 3}, "png", "image/png", 20, 20, 3);
    }

    private StoredMedia storedMedia() {
        return new StoredMedia("2026-07-22/image/test.png", "image/png", "png", 3, "abc", 20, 20);
    }
}
