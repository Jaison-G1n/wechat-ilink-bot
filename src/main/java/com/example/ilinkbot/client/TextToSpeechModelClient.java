package com.example.ilinkbot.client;

import com.example.ilinkbot.config.TextToSpeechProperties;
import com.example.ilinkbot.model.voice.GeneratedAudio;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class TextToSpeechModelClient {

    public static final String ERROR_DISABLED = "TTS_DISABLED";
    public static final String ERROR_MISSING_VOICE = "TTS_MISSING_VOICE_ID";
    public static final String ERROR_INVALID_RESPONSE = "TTS_INVALID_RESPONSE";
    public static final String ERROR_UNSAFE_URL = "TTS_UNSAFE_AUDIO_URL";
    public static final String ERROR_DOWNLOAD = "TTS_AUDIO_DOWNLOAD_FAILED";
    public static final String ERROR_TOO_LARGE = "TTS_AUDIO_TOO_LARGE";
    public static final String ERROR_NETWORK = "TTS_NETWORK_ERROR";
    public static final String ERROR_TEXT_TOO_LONG = "TTS_TEXT_TOO_LONG";
    public static final String ERROR_INVALID_PARAMETER = "TTS_INVALID_PARAMETER";

    private static final String GENERATION_PATH = "/services/aigc/multimodal-generation/generation";
    private static final int MAX_ERROR_BODY_LOG_CHARS = 500;
    private static final Pattern QUOTED_VOICE_PATTERN = Pattern.compile("(?i)(voice\\s*['\"])([^'\"]+)(['\"])");

    private final ObjectMapper objectMapper;

    public GeneratedAudio synthesize(String text, TextToSpeechProperties properties) {
        if (!properties.isEnabled()) {
            throw new IllegalStateException(ERROR_DISABLED);
        }
        if (!StringUtils.hasText(properties.getApiKey()) || !properties.hasConfiguredVoice()) {
            throw new IllegalStateException(ERROR_MISSING_VOICE);
        }

        long start = System.currentTimeMillis();

        String voiceId = properties.getModel().getVoiceId();

        try {
            HttpClient httpClient = newHttpClient(properties.getRequest().getTimeout());
            Object body = requestBody(text, properties);
            String jsonBody = objectMapper.writeValueAsString(body);

            log.warn("FINAL HTTP BODY={}", jsonBody);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint(properties)))
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .header("Content-Type", "application/json")
                    .timeout(properties.getRequest().getTimeout())
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(body),
                            StandardCharsets.UTF_8
                    ))
                    .build();

            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() < 200 || response.statusCode() >= 300) {

                TtsErrorDetails errorDetails = parseErrorDetails(response.body(), properties);

                log.warn(
                        "TTS call failed status={} code={} message={} requestId={} model={} voiceId={} textLength={}",
                        response.statusCode(),
                        errorDetails.code(),
                        errorDetails.message(),
                        errorDetails.requestId(),
                        properties.getModel().getName(),
                        voiceId,
                        text.length()
                );

                throw new IllegalStateException(
                        mapHttpError(response.statusCode(), errorDetails)
                );
            }

            String audioUrl = parseAudioUrl(response.body());

            AudioDownload audioDownload = downloadAudio(audioUrl, properties);

            String format = detectAudioFormat(
                    audioDownload.bytes(),
                    audioDownload.contentType()
            );

            log.info(
                    "TTS call succeeded model={} voiceId={} format={} size={} elapsedMs={}",
                    properties.getModel().getName(),
                    voiceId,
                    format,
                    audioDownload.bytes().length,
                    System.currentTimeMillis() - start
            );

            return new GeneratedAudio(
                    audioDownload.bytes(),
                    format,
                    mimeType(format),
                    null,
                    null,
                    null,
                    null,
                    properties.getModel().getName(),
                    properties.maskedVoiceId()
            );

        } catch (IOException e) {
            log.error(
                    "TTS network error model={} textLength={}",
                    properties.getModel().getName(),
                    text.length(),
                    e
            );
            throw new IllegalStateException(ERROR_NETWORK, e);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();

            log.error(
                    "TTS call interrupted model={} textLength={}",
                    properties.getModel().getName(),
                    text.length(),
                    e
            );

            throw new IllegalStateException(ERROR_NETWORK, e);
        }
    }

    private ObjectNode requestBody(String text, TextToSpeechProperties properties) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", properties.getModel().getName());
        ObjectNode input = root.putObject("input");
        input.put("text", text);
        input.put("voice", properties.getModel().getVoiceId());
        input.put("stream", false);
        return root;
    }

    private String parseAudioUrl(String body) throws IOException {
        JsonNode root = objectMapper.readTree(body);
        String url = root.path("output").path("audio").path("url").asText("");
        if (!StringUtils.hasText(url)) {
            throw new IllegalStateException(ERROR_INVALID_RESPONSE);
        }
        return url;
    }

    private AudioDownload downloadAudio(String audioUrl, TextToSpeechProperties properties) throws IOException, InterruptedException {
        URI uri = URI.create(audioUrl);
        if (!isAllowedAudioUrlScheme(uri)) {
            throw new IllegalStateException(ERROR_UNSAFE_URL);
        }

        HttpClient httpClient = newHttpClient(properties.getRequest().getTimeout());
        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(properties.getRequest().getTimeout())
                .GET()
                .build();
        HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException(ERROR_DOWNLOAD);
        }
        byte[] bytes = readLimited(response.body(), properties.getRequest().getMaxDownloadBytes());
        return new AudioDownload(bytes, response.headers().firstValue("Content-Type").orElse(""));
    }

    private boolean isAllowedAudioUrlScheme(URI uri) {
        return "https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme());
    }

    private byte[] readLimited(InputStream inputStream, long maxBytes) throws IOException {
        try (InputStream input = inputStream;
             ByteArrayOutputStream output = new ByteArrayOutputStream((int) Math.min(maxBytes, 8192))) {
            byte[] buffer = new byte[8192];
            long total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IllegalStateException(ERROR_TOO_LARGE);
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private HttpClient newHttpClient(Duration timeout) {
        return HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    private String endpoint(TextToSpeechProperties properties) {
        return properties.getBaseUrl().replaceAll("/+$", "") + GENERATION_PATH;
    }

    private String mapHttpError(int statusCode, TtsErrorDetails errorDetails) {
        if (statusCode == 400 && isInputLengthError(errorDetails)) {
            return ERROR_TEXT_TOO_LONG;
        }
        if (statusCode == 400) {
            return ERROR_INVALID_PARAMETER;
        }
        return ERROR_NETWORK;
    }

    private boolean isInputLengthError(TtsErrorDetails errorDetails) {
        String code = errorDetails.code() == null ? "" : errorDetails.code().toLowerCase();
        String message = errorDetails.message() == null ? "" : errorDetails.message().toLowerCase();
        return code.contains("invalidparameter")
                && message.contains("input")
                && message.contains("length");
    }

    private String detectAudioFormat(byte[] bytes, String contentType) {
        ByteBuffer head = ByteBuffer.wrap(bytes, 0, Math.min(bytes.length, 16));
        byte[] prefix = new byte[head.remaining()];
        head.get(prefix);
        String hex = HexFormat.of().formatHex(prefix);
        String format = null;
        if (hex.startsWith("52494646") && bytes.length > 12 && bytes[8] == 'W' && bytes[9] == 'A' && bytes[10] == 'V' && bytes[11] == 'E') {
            format = "wav";
        } else if (hex.startsWith("494433") || (bytes.length > 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xE0) == 0xE0)) {
            format = "mp3";
        } else if (contentType != null && contentType.toLowerCase().contains("wav")) {
            format = "wav";
        } else if (contentType != null && contentType.toLowerCase().contains("mpeg")) {
            format = "mp3";
        }

        if (format == null) {
            throw new IllegalStateException(ERROR_INVALID_RESPONSE);
        }
        validateContentType(contentType, format);
        return format;
    }

    private void validateContentType(String contentType, String format) {
        if (!StringUtils.hasText(contentType)) {
            return;
        }
        String lower = contentType.toLowerCase();
        if (lower.contains("audio") || lower.contains("octet-stream")) {
            return;
        }
        if (lower.contains("wav") && "wav".equals(format)) {
            return;
        }
        if ((lower.contains("mpeg") || lower.contains("mp3")) && "mp3".equals(format)) {
            return;
        }
        throw new IllegalStateException(ERROR_INVALID_RESPONSE);
    }

    private String mimeType(String format) {
        return switch (format) {
            case "wav" -> "audio/wav";
            case "mp3" -> "audio/mpeg";
            default -> "application/octet-stream";
        };
    }

    TtsErrorDetails parseErrorDetails(String body, TextToSpeechProperties properties) {
        String safeBody = sanitizeErrorText(body, properties);
        if (!StringUtils.hasText(safeBody)) {
            return new TtsErrorDetails("", "", "", "");
        }
        try {
            JsonNode root = objectMapper.readTree(safeBody);
            return new TtsErrorDetails(
                    safeText(root.path("request_id").asText(""), properties),
                    safeText(root.path("code").asText(""), properties),
                    safeText(root.path("message").asText(""), properties),
                    ""
            );
        } catch (IOException e) {
            return new TtsErrorDetails("", "", truncate(safeBody), truncate(safeBody));
        }
    }

    private String sanitizeErrorText(String text, TextToSpeechProperties properties) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        String safe = text;
        if (StringUtils.hasText(properties.getApiKey())) {
            safe = safe.replace(properties.getApiKey(), "***");
        }
        if (StringUtils.hasText(properties.getModel().getVoiceId())) {
            safe = safe.replace(properties.getModel().getVoiceId(), properties.maskedVoiceId());
        }
        safe = maskQuotedVoiceValues(safe);
        return truncate(safe);
    }

    private String safeText(String text, TextToSpeechProperties properties) {
        return sanitizeErrorText(text, properties);
    }

    private String maskQuotedVoiceValues(String text) {
        Matcher matcher = QUOTED_VOICE_PATTERN.matcher(text);
        StringBuilder safe = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(safe, Matcher.quoteReplacement(matcher.group(1) + maskSecret(matcher.group(2)) + matcher.group(3)));
        }
        matcher.appendTail(safe);
        return safe.toString();
    }

    private String maskSecret(String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() <= 8) {
            return "****";
        }
        return trimmed.substring(0, 4) + "****" + trimmed.substring(trimmed.length() - 4);
    }

    private String truncate(String text) {
        if (text == null || text.length() <= MAX_ERROR_BODY_LOG_CHARS) {
            return text;
        }
        return text.substring(0, MAX_ERROR_BODY_LOG_CHARS);
    }


    public GeneratedAudio synthesize(String text, TextToSpeechProperties properties, String voiceId) {
        if (!properties.isEnabled()) {
            throw new IllegalStateException(ERROR_DISABLED);
        }
        if (!StringUtils.hasText(properties.getApiKey()) || !StringUtils.hasText(voiceId)) {
            throw new IllegalStateException(ERROR_MISSING_VOICE);
        }

        long start = System.currentTimeMillis();
        String maskedOverride = maskSecret(voiceId);
        try {
            HttpClient httpClient = newHttpClient(properties.getRequest().getTimeout());
            ObjectNode body = requestBody(text, properties, voiceId);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint(properties)))
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .header("Content-Type", "application/json")
                    .timeout(properties.getRequest().getTimeout())
                    .POST(HttpRequest.BodyPublishers.ofString(
                            objectMapper.writeValueAsString(body),
                            StandardCharsets.UTF_8
                    ))
                    .build();

            log.warn(
                    "REAL TTS REQUEST BODY={}",
                    body.toString()
            );

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                TtsErrorDetails errorDetails = parseErrorDetails(response.body(), properties);
                log.warn(
                        "TTS call failed status={} code={} message={} requestId={} model={} voiceId={} textLength={}",
                        response.statusCode(),
                        errorDetails.code(),
                        errorDetails.message(),
                        errorDetails.requestId(),
                        properties.getModel().getName(),
                        maskedOverride,
                        text.length()
                );
                throw new IllegalStateException(mapHttpError(response.statusCode(), errorDetails));
            }

            String audioUrl = parseAudioUrl(response.body());
            AudioDownload audioDownload = downloadAudio(audioUrl, properties);
            String format = detectAudioFormat(audioDownload.bytes(), audioDownload.contentType());
            log.info(
                    "TTS call succeeded model={} voiceId={} format={} size={} elapsedMs={}",
                    properties.getModel().getName(),
                    maskedOverride,
                    format,
                    audioDownload.bytes().length,
                    System.currentTimeMillis() - start
            );
            return new GeneratedAudio(
                    audioDownload.bytes(),
                    format,
                    mimeType(format),
                    null,
                    null,
                    null,
                    null,
                    properties.getModel().getName(),
                    maskedOverride
            );
        } catch (IOException e) {
            log.error("TTS network error model={} textLength={}", properties.getModel().getName(), text.length(), e);
            throw new IllegalStateException(ERROR_NETWORK, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("TTS call interrupted model={} textLength={}", properties.getModel().getName(), text.length(), e);
            throw new IllegalStateException(ERROR_NETWORK, e);
        }
    }

    private ObjectNode requestBody(String text, TextToSpeechProperties properties, String voiceId) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", properties.getModel().getName());
        ObjectNode input = root.putObject("input");
        input.put("text", text);
        input.put("voice", voiceId);
        input.put("stream", false);
        return root;
    }

    private record AudioDownload(byte[] bytes, String contentType) {

        private AudioDownload {
            if (bytes == null || bytes.length == 0) {
                throw new IllegalStateException(ERROR_DOWNLOAD);
            }
        }
    }

    record TtsErrorDetails(String requestId, String code, String message, String rawBody) {
    }
}
