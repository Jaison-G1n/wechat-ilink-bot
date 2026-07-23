package com.example.ilinkbot.storage;

import com.example.ilinkbot.config.MediaStorageProperties;
import com.example.ilinkbot.db.enums.MediaType;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Service;

@Service
public class LocalMediaStorageService implements MediaStorageService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);
    private final MediaStorageProperties properties;
    private final Path root;

    public LocalMediaStorageService(MediaStorageProperties properties) {
        this.properties = properties;
        this.root = Path.of(properties.getRootDirectory()).toAbsolutePath().normalize();
    }

    @Override
    public StoredMedia store(MediaStorageRequest request) {
        if (request == null || request.mediaType() == null || request.bytes() == null || request.bytes().length == 0) {
            throw new IllegalArgumentException("media request and bytes must not be empty");
        }
        long max = maxBytes(request.mediaType());
        if (request.bytes().length > max) {
            throw new IllegalArgumentException("media exceeds configured size limit");
        }
        Detected detected = detect(request.bytes(), request.declaredMimeType(), request.mediaType());
        Instant createdAt = request.createdAt() == null ? Instant.now() : request.createdAt();
        Path relative = Path.of(DAY.format(createdAt), directory(request.mediaType()), UUID.randomUUID() + "." + detected.extension());
        Path target = resolve(relative.toString().replace('\\', '/'));
        Path temporary = target.resolveSibling(target.getFileName() + ".part");
        try {
            Files.createDirectories(root);
            Path realRoot = root.toRealPath();
            Files.createDirectories(target.getParent());
            Path realParent = target.getParent().toRealPath();
            if (!realParent.startsWith(realRoot)) {
                throw new IllegalArgumentException("storage path escapes media root through symbolic link");
            }
            target = realParent.resolve(target.getFileName());
            temporary = target.resolveSibling(target.getFileName() + ".part");
            Files.write(temporary, request.bytes());
            try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
            Integer width = null, height = null;
            if (isImage(request.mediaType())) {
                try (ByteArrayInputStream input = new ByteArrayInputStream(request.bytes())) {
                    BufferedImage image = ImageIO.read(input);
                    if (image != null) { width = image.getWidth(); height = image.getHeight(); }
                }
            }
            return new StoredMedia(relative.toString().replace('\\', '/'), detected.mimeType(), detected.extension(), request.bytes().length, sha256(request.bytes()), width, height);
        } catch (IOException e) {
            throw new IllegalStateException("local media storage failed", e);
        } finally {
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
        }
    }

    @Override public void delete(String path) { try { Path resolved = resolve(path); if (Files.exists(resolved)) Files.delete(resolveExisting(path)); } catch (IOException e) { throw new IllegalStateException("media deletion failed", e); } }
    @Override public boolean exists(String path) { try { resolveExisting(path); return true; } catch (IllegalArgumentException e) { return false; } }
    @Override public Path resolve(String path) {
        if (path == null || path.isBlank()) throw new IllegalArgumentException("relative storage path must not be blank");
        Path relative = Path.of(path);
        if (relative.isAbsolute()) throw new IllegalArgumentException("storage path must be relative");
        for (Path segment : relative) {
            if ("..".equals(segment.toString())) throw new IllegalArgumentException("storage path contains parent traversal");
        }
        Path result = root.resolve(relative).normalize();
        if (!result.startsWith(root)) throw new IllegalArgumentException("storage path escapes media root");
        return result;
    }
    @Override public Path resolveExisting(String path) {
        Path lexical = resolve(path);
        try {
            if (!Files.isDirectory(root)) throw new IllegalArgumentException("media root does not exist");
            Path realRoot = root.toRealPath();
            Path real = lexical.toRealPath();
            if (!real.startsWith(realRoot) || !Files.isRegularFile(real)) {
                throw new IllegalArgumentException("storage path is not a regular file inside media root");
            }
            return real;
        } catch (IOException e) {
            throw new IllegalArgumentException("stored media does not exist", e);
        }
    }
    private boolean isImage(MediaType type) { return type == MediaType.IMAGE || type == MediaType.GENERATED_IMAGE; }
    private boolean isAudio(MediaType type) { return type == MediaType.AUDIO || type == MediaType.GENERATED_AUDIO; }
    private long maxBytes(MediaType type) {
        if (isImage(type)) return properties.getMaxImageBytes();
        if (isAudio(type)) return properties.getMaxAudioBytes();
        if (type == MediaType.VIDEO) return properties.getMaxVideoBytes();
        if (type == MediaType.FILE) return properties.getMaxFileBytes();
        throw new IllegalArgumentException("unsupported media type");
    }
    private String directory(MediaType type) { return switch (type) { case IMAGE -> "image"; case AUDIO -> "audio"; case GENERATED_IMAGE -> "generated-image"; case GENERATED_AUDIO -> "generated-audio"; case VIDEO -> "video"; case FILE -> "file"; }; }
    private Detected detect(byte[] b, String declared, MediaType type) {
        if (type == MediaType.FILE) return detectFile(declared);
        Detected detected = null;
        if (b.length >= 8 && b[0] == (byte) 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') detected = new Detected("image/png", "png", Kind.IMAGE);
        else if (b.length >= 3 && b[0] == (byte) 0xFF && b[1] == (byte) 0xD8 && b[2] == (byte) 0xFF) detected = new Detected("image/jpeg", "jpg", Kind.IMAGE);
        else if (b.length >= 3 && b[0] == 'I' && b[1] == 'D' && b[2] == '3') detected = new Detected("audio/mpeg", "mp3", Kind.AUDIO);
        else if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xE0) == 0xE0) detected = new Detected("audio/mpeg", "mp3", Kind.AUDIO);
        else if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'A' && b[10] == 'V' && b[11] == 'E') detected = new Detected("audio/wav", "wav", Kind.AUDIO);
        else if (b.length >= 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') detected = new Detected("video/mp4", "mp4", Kind.VIDEO);
        if (detected == null) throw new IllegalArgumentException("unknown media format");
        if ((isImage(type) && detected.kind() != Kind.IMAGE)
                || (isAudio(type) && detected.kind() != Kind.AUDIO)
                || (type == MediaType.VIDEO && detected.kind() != Kind.VIDEO)) {
            throw new IllegalArgumentException("media bytes do not match requested media type");
        }
        return detected;
    }
    private Detected detectFile(String declared) {
        String mime = declared == null ? "" : declared.toLowerCase();
        if (mime.contains("wordprocessingml")) return new Detected("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx", Kind.FILE);
        if (mime.contains("spreadsheetml")) return new Detected("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx", Kind.FILE);
        if (mime.contains("pdf")) return new Detected("application/pdf", "pdf", Kind.FILE);
        if (mime.contains("markdown")) return new Detected("text/markdown; charset=UTF-8", "md", Kind.FILE);
        if (mime.contains("text/plain")) return new Detected("text/plain; charset=UTF-8", "txt", Kind.FILE);
        return new Detected("application/octet-stream", "bin", Kind.FILE);
    }
    private String sha256(byte[] bytes) { try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); } }
    private enum Kind { IMAGE, AUDIO, VIDEO, FILE }
    private record Detected(String mimeType, String extension, Kind kind) { }
}
