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

    @Test void storesGeneratedDocumentInFileDirectory() {
        LocalMediaStorageService service = service();
        StoredMedia stored = service.store(new MediaStorageRequest(new byte[]{'P', 'K', 3, 4}, MediaType.FILE,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", Instant.parse("2026-07-22T00:00:00Z")));
        assertThat(stored.relativeStoragePath()).matches("2026-07-22/file/[0-9a-f-]+\\.docx");
        assertThat(service.exists(stored.relativeStoragePath())).isTrue();
    }

    private LocalMediaStorageService service() { MediaStorageProperties properties = new MediaStorageProperties(); properties.setRootDirectory(directory.toString()); return new LocalMediaStorageService(properties); }
    private byte[] pngBytes() throws Exception { ByteArrayOutputStream output = new ByteArrayOutputStream(); javax.imageio.ImageIO.write(new BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB), "png", output); return output.toByteArray(); }
}
