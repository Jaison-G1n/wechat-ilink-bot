package com.example.ilinkbot.client;

import com.example.ilinkbot.config.AudioProperties;
import com.example.ilinkbot.model.audio.AudioAnalysisResult;
import com.example.ilinkbot.model.audio.AudioPayload;
import com.example.ilinkbot.model.multimodal.ModelChatRequest;
import com.example.ilinkbot.model.multimodal.ModelMessage;
import com.example.ilinkbot.model.multimodal.ModelMessageContent;
import com.example.ilinkbot.model.multimodal.ModelStreamOptions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class AudioModelClient {

    public static final String ERROR_AUTH = "MODEL_AUTH_FAILED";
    public static final String ERROR_FORBIDDEN = "MODEL_FORBIDDEN";
    public static final String ERROR_RATE_LIMITED = "MODEL_RATE_LIMITED";
    public static final String ERROR_SERVER = "MODEL_SERVER_ERROR";
    public static final String ERROR_TIMEOUT = "MODEL_TIMEOUT";
    public static final String ERROR_NETWORK = "MODEL_NETWORK_ERROR";
    public static final String ERROR_BAD_REQUEST = "MODEL_BAD_REQUEST";
    public static final String ERROR_EMPTY_RESPONSE = "MODEL_EMPTY_RESPONSE";
    public static final String ERROR_PARSE = "MODEL_STREAM_PARSE_ERROR";
    public static final String ERROR_DISABLED = "AUDIO_DISABLED";
    public static final String ERROR_INVALID_AUDIO = "INVALID_AUDIO";
    public static final String ERROR_AUDIO_TOO_LARGE_FOR_MODEL = "AUDIO_TOO_LARGE_FOR_MODEL";

    private final ObjectMapper objectMapper;

    public AudioAnalysisResult analyze(AudioPayload audio, String instruction, AudioProperties properties) {
        if (!properties.isEnabled() || !properties.getModel().isEnabled()) {
            return AudioAnalysisResult.failure(ERROR_DISABLED, "语音理解服务未开启");
        }
        if (audio == null || audio.bytes() == null || audio.bytes().length == 0 || !StringUtils.hasText(audio.format())) {
            return AudioAnalysisResult.failure(ERROR_INVALID_AUDIO, "语音内容为空或格式未知");
        }

        String base64 = Base64.getEncoder().encodeToString(audio.bytes());
        if (base64.length() >= properties.getModel().getMaxBase64Length()) {
            log.warn("语音 Base64 超过限制 format={} size={} base64Length={}",
                    audio.format(), audio.size(), base64.length());
            return AudioAnalysisResult.failure(ERROR_AUDIO_TOO_LARGE_FOR_MODEL, "语音转换后过大");
        }

        String dataUrl = "data:" + audio.mimeType() + ";base64," + base64;
        String prompt = StringUtils.hasText(instruction)
                ? properties.getModel().getPrompt() + "\n用户任务：" + instruction
                : properties.getModel().getPrompt();
        ModelChatRequest request = new ModelChatRequest(
                properties.getModel().getModel(),
                List.of(new ModelMessage(
                        "user",
                        List.of(
                                ModelMessageContent.audio(dataUrl, audio.format()),
                                ModelMessageContent.text(prompt)
                        )
                )),
                List.of("text"),
                true,
                new ModelStreamOptions(true)
        );

        AudioAnalysisResult result = streamText(request, properties.getModel());
        if (!result.success()) {
            return result;
        }
        return AudioAnalysisResult.success(truncateReply(result.content(), properties.getModel().getMaxReplyCharacters()));
    }

    public AudioAnalysisResult streamText(ModelChatRequest request, AudioProperties.ModelConfig properties) {
        long start = System.currentTimeMillis();
        try {
            HttpResponse<Stream<String>> response = send(request, properties.getApiKey(), properties.getBaseUrl(),
                    properties.getConnectTimeout(), properties.getRequestTimeout());
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                log.warn("音频模型调用失败 status={} requestId={} elapsedMs={}",
                        status, requestId(response), System.currentTimeMillis() - start);
                return httpFailure(status);
            }

            String content;
            try (Stream<String> lines = response.body()) {
                content = parseSseText(lines);
            }

            if (!StringUtils.hasText(content)) {
                return AudioAnalysisResult.failure(ERROR_EMPTY_RESPONSE, "模型返回为空");
            }
            log.info("音频模型调用成功 model={} replyLength={} elapsedMs={}",
                    properties.getModel(), content.length(), System.currentTimeMillis() - start);
            return AudioAnalysisResult.success(content);
        } catch (HttpTimeoutException e) {
            log.error("音频模型调用超时 model={}", properties.getModel(), e);
            return AudioAnalysisResult.failure(ERROR_TIMEOUT, "请求超时");
        } catch (IOException e) {
            log.error("音频模型网络异常 model={}", properties.getModel(), e);
            return AudioAnalysisResult.failure(ERROR_NETWORK, "网络异常");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("音频模型调用被中断 model={}", properties.getModel(), e);
            return AudioAnalysisResult.failure(ERROR_NETWORK, "请求被中断");
        } catch (RuntimeException e) {
            log.error("音频模型调用异常 model={}", properties.getModel(), e);
            return AudioAnalysisResult.failure(ERROR_PARSE, "流式响应解析失败");
        }
    }

    public String parseSseText(Stream<String> lines) {
        StringBuilder result = new StringBuilder();
        lines.filter(line -> line != null && !line.isBlank())
                .filter(line -> line.startsWith("data:"))
                .map(line -> line.substring("data:".length()).trim())
                .takeWhile(data -> !"[DONE]".equals(data))
                .forEach(data -> appendText(result, data));
        return result.toString().trim();
    }

    private HttpResponse<Stream<String>> send(
            ModelChatRequest request,
            String apiKey,
            String baseUrl,
            Duration connectTimeout,
            Duration requestTimeout
    ) throws IOException, InterruptedException {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(chatCompletionUri(baseUrl))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .timeout(requestTimeout)
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(request), StandardCharsets.UTF_8))
                .build();
        return httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofLines());
    }

    private void appendText(StringBuilder result, String data) {
        try {
            JsonNode root = objectMapper.readTree(data);
            JsonNode deltaContent = root.path("choices").path(0).path("delta").path("content");
            if (deltaContent.isTextual()) {
                result.append(deltaContent.asText());
            }
            JsonNode messageContent = root.path("choices").path(0).path("message").path("content");
            if (messageContent.isTextual()) {
                result.append(messageContent.asText());
            }
        } catch (IOException e) {
            throw new IllegalStateException("解析音频模型 SSE 文本失败", e);
        }
    }

    private URI chatCompletionUri(String baseUrl) {
        String normalizedBaseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return URI.create(normalizedBaseUrl + "/chat/completions");
    }

    private String requestId(HttpResponse<?> response) {
        return response.headers()
                .firstValue("x-request-id")
                .or(() -> response.headers().firstValue("X-Request-Id"))
                .orElse("unknown");
    }

    private AudioAnalysisResult httpFailure(int status) {
        return switch (status) {
            case 400 -> AudioAnalysisResult.failure(ERROR_BAD_REQUEST, "请求参数或音频格式错误");
            case 401 -> AudioAnalysisResult.failure(ERROR_AUTH, "API Key 无效");
            case 403 -> AudioAnalysisResult.failure(ERROR_FORBIDDEN, "权限或额度不可用");
            case 429 -> AudioAnalysisResult.failure(ERROR_RATE_LIMITED, "请求被限流");
            default -> {
                if (status >= 500) {
                    yield AudioAnalysisResult.failure(ERROR_SERVER, "服务异常");
                }
                yield AudioAnalysisResult.failure(ERROR_NETWORK, "请求失败");
            }
        };
    }

    private String truncateReply(String content, int maxReplyCharacters) {
        if (!StringUtils.hasText(content)) {
            return "";
        }
        if (maxReplyCharacters <= 0 || content.length() <= maxReplyCharacters) {
            return content;
        }
        return content.substring(0, Math.max(0, maxReplyCharacters - 1)) + "…";
    }
}
