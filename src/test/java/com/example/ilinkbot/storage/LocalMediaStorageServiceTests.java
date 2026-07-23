package com.example.ilinkbot.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.ilinkbot.config.MediaStorageProperties;
import com.example.ilinkbot.db.enums.MediaType;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalMediaStorageServiceTests {
    @TempDir Path directory;

    @Test void storesPngWithRelativeUuidPathAndSha256() throws Exception {
        LocalMediaStorageService service = service();
        byte[] png = pngBytes();
        StoredMedia stored = service.store(new MediaStorageRequest(png, MediaType.IMAGE, "image/png", Instant.parse("2026-07-21T00:00:00Z")));
        assertThat(stored.relativeStoragePath()).matches("2026-07-21/image/[0-9a-f-]+\\.png");
        assertThat(stored.sha256()).hasSize(64);
        assertThat(Files.exists(service.resolve(stored.relativeStoragePath()))).isTrue();
    }

    @Test void detectsMp3FrameAndRejectsPathEscapeAndOversize() {
        LocalMediaStorageService service = service();
        StoredMedia mp3 = service.store(new MediaStorageRequest(new byte[]{(byte)0xFF,(byte)0xFB,0,0}, MediaType.GENERATED_AUDIO, null, Instant.now()));
        assertThat(mp3.extension()).isEqualTo("mp3");
        assertThatThrownBy(() -> service.resolve("../outside.mp3")).isInstanceOf(IllegalArgumentException.class);
        MediaStorageProperties small = new MediaStorageProperties(); small.setRootDirectory(directory.resolve("small").toString()); small.setMaxAudioBytes(1);
        assertThatThrownBy(() -> new LocalMediaStorageService(small).store(new MediaStorageRequest(new byte[]{1,2}, MediaType.AUDIO, null, Instant.now()))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void storesMp4UsingFtypAtOffsetFourAndVideoLimit() throws Exception {
        LocalMediaStorageService service = service();
        byte[] mp4 = minimalMp4();

        StoredMedia stored = service.store(new MediaStorageRequest(
                mp4,
                MediaType.VIDEO,
                "video/mp4",
                Instant.parse("2026-07-22T00:00:00Z")
        ));

        assertThat(stored.relativeStoragePath()).matches("2026-07-22/video/[0-9a-f-]+\\.mp4");
        assertThat(stored.mimeType()).isEqualTo("video/mp4");
        assertThat(stored.sha256()).isEqualTo("754ed2f212d495ae30ef2f68f8ab18b0ab162ce669f768373d79f72f1ba3c3bd");
        assertThat(Files.readAllBytes(service.resolveExisting(stored.relativeStoragePath()))).containsExactly(mp4);

        MediaStorageProperties small = new MediaStorageProperties();
        small.setRootDirectory(directory.resolve("small-video").toString());
        small.setMaxVideoBytes(mp4.length - 1L);
        assertThatThrownBy(() -> new LocalMediaStorageService(small).store(
                new MediaStorageRequest(mp4, MediaType.VIDEO, "video/mp4", Instant.now())
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAbsoluteUnknownAndMismatchedMediaPaths() {
        LocalMediaStorageService service = service();

        assertThatThrownBy(() -> service.resolve(directory.resolve("inside.mp3").toString()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.store(new MediaStorageRequest(
                new byte[]{1, 2, 3, 4, 5, 6, 7, 8}, MediaType.VIDEO, "video/mp4", Instant.now()
        ))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.store(new MediaStorageRequest(
                minimalMp4(), MediaType.AUDIO, "audio/mpeg", Instant.now()
        ))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void storesGeneratedFileUsingDeclaredMimeTypeAndFileLimit() throws Exception {
        LocalMediaStorageService service = service();
        byte[] document = {1, 2, 3, 4};

        StoredMedia stored = service.store(new MediaStorageRequest(
                document,
                MediaType.FILE,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                Instant.parse("2026-07-23T00:00:00Z")
        ));

        assertThat(stored.relativeStoragePath()).matches("2026-07-23/file/[0-9a-f-]+\\.docx");
        assertThat(stored.mimeType()).isEqualTo("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        assertThat(Files.readAllBytes(service.resolveExisting(stored.relativeStoragePath()))).containsExactly(document);

        MediaStorageProperties small = new MediaStorageProperties();
        small.setRootDirectory(directory.resolve("small-file").toString());
        small.setMaxFileBytes(document.length - 1L);
        assertThatThrownBy(() -> new LocalMediaStorageService(small).store(new MediaStorageRequest(
                document, MediaType.FILE, "application/pdf", Instant.now()
        ))).isInstanceOf(IllegalArgumentException.class);
    }

    private LocalMediaStorageService service() { MediaStorageProperties properties = new MediaStorageProperties(); properties.setRootDirectory(directory.toString()); return new LocalMediaStorageService(properties); }
    private byte[] pngBytes() throws Exception { ByteArrayOutputStream output = new ByteArrayOutputStream(); javax.imageio.ImageIO.write(new BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB), "png", output); return output.toByteArray(); }
    private byte[] minimalMp4() { return new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 0, 'i', 's', 'o', 'm', 'm', 'p', '4', '2'}; }
}
