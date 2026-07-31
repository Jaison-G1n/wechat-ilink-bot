package com.example.ilinkbot.service.blogger;

import com.example.ilinkbot.config.MediaStorageProperties;
import com.example.ilinkbot.config.XiaohongshuMcpProperties;
import com.example.ilinkbot.model.content.dto.DraftResult.DraftMediaItem;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Converts draft image URLs or local storage paths into MCP-readable absolute paths. */
@Slf4j
@Service
public class XiaohongshuMediaPreparationService {

    private final XiaohongshuMcpProperties properties;
    private final MediaStorageProperties mediaStorageProperties;
    private final HttpClient httpClient;

    public XiaohongshuMediaPreparationService(
            XiaohongshuMcpProperties properties, MediaStorageProperties mediaStorageProperties) {
        this.properties = properties;
        this.mediaStorageProperties = mediaStorageProperties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getRequestTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public List<Path> prepare(long draftId, List<DraftMediaItem> mediaItems) {
        if (mediaItems == null || mediaItems.isEmpty()) {
            throw new IllegalArgumentException("PUBLISH_DRAFT_MEDIA_REQUIRED");
        }
        Path targetDirectory = Path.of(properties.getMediaDirectory())
                .toAbsolutePath().normalize().resolve(Long.toString(draftId)).normalize();
        try {
            Files.createDirectories(targetDirectory);
            List<DraftMediaItem> sorted = mediaItems.stream()
                    .filter(item -> item != null && StringUtils.hasText(item.mediaUrl()))
                    .sorted(Comparator.comparingInt(DraftMediaItem::sortOrder))
                    .toList();
            List<Path> paths = new ArrayList<>(sorted.size());
            for (int index = 0; index < sorted.size(); index++) {
                paths.add(prepareOne(sorted.get(index).mediaUrl(), targetDirectory, index + 1));
            }
            if (paths.isEmpty()) {
                throw new IllegalArgumentException("PUBLISH_DRAFT_MEDIA_REQUIRED");
            }
            return List.copyOf(paths);
        } catch (IOException exception) {
            throw new IllegalStateException("XHS_MEDIA_PREPARE_FAILED", exception);
        }
    }

    private Path prepareOne(String raw, Path targetDirectory, int index) throws IOException {
        URI uri = parseUri(raw);
        if (uri != null && ("http".equalsIgnoreCase(uri.getScheme())
                || "https".equalsIgnoreCase(uri.getScheme()))) {
            return download(uri, targetDirectory, index);
        }
        Path source = resolveStoredPath(raw);
        String extension = extension(source.getFileName().toString());
        Path target = targetDirectory.resolve(String.format("%02d%s", index, extension)).normalize();
        Files.copy(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return target;
    }

    private Path download(URI uri, Path targetDirectory, int index) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(properties.getRequestTimeout())
                .header("User-Agent", "wechat-ilink-bot/xiaohongshu-mcp")
                .GET()
                .build();
        HttpResponse<byte[]> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("XHS_MEDIA_DOWNLOAD_INTERRUPTED", exception);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("XHS_MEDIA_DOWNLOAD_HTTP_" + response.statusCode());
        }
        byte[] bytes = response.body();
        if (bytes.length == 0 || bytes.length > properties.getMaxImageBytes()) {
            throw new IOException("XHS_MEDIA_SIZE_INVALID");
        }
        String extension = extension(uri.getPath());
        if ("".equals(extension)) {
            extension = extensionFromContentType(response.headers().firstValue("Content-Type").orElse(null));
        }
        Path target = targetDirectory.resolve(String.format("%02d%s", index, extension)).normalize();
        Files.write(target, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        return target;
    }

    private Path resolveStoredPath(String raw) throws IOException {
        Path root = Path.of(mediaStorageProperties.getRootDirectory()).toAbsolutePath().normalize();
        Path candidate = raw.startsWith("file:")
                ? Path.of(URI.create(raw))
                : Path.of(raw);
        if (!candidate.isAbsolute()) {
            candidate = root.resolve(candidate);
        }
        Path realRoot = root.toRealPath();
        Path real = candidate.normalize().toRealPath();
        if (!real.startsWith(realRoot) || !Files.isRegularFile(real)) {
            throw new IOException("XHS_MEDIA_PATH_NOT_ALLOWED");
        }
        return real;
    }

    private URI parseUri(String value) {
        try {
            return URI.create(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String extension(String value) {
        if (value == null) return "";
        String lower = value.toLowerCase();
        int query = lower.indexOf('?');
        if (query >= 0) lower = lower.substring(0, query);
        int dot = lower.lastIndexOf('.');
        if (dot < 0) return "";
        String suffix = lower.substring(dot);
        return switch (suffix) {
            case ".jpg", ".jpeg" -> ".jpg";
            case ".png" -> ".png";
            case ".webp" -> ".webp";
            default -> "";
        };
    }

    private String extensionFromContentType(String contentType) {
        if (contentType == null) return ".jpg";
        String lower = contentType.toLowerCase();
        if (lower.contains("png")) return ".png";
        if (lower.contains("webp")) return ".webp";
        return ".jpg";
    }
}
