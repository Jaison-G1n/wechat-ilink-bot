package com.example.ilinkbot.client;

import com.example.ilinkbot.config.VisionModelProperties;
import com.example.ilinkbot.model.image.VisionAnalysisResult;
import com.example.ilinkbot.model.multimodal.ModelChatRequest;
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
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class VisionModelClient {

    public static final String ERROR_AUTH = "MODEL_AUTH_FAILED";

    public static final String ERROR_FORBIDDEN = "MODEL_FORBIDDEN";

    public static final String ERROR_RATE_LIMITED = "MODEL_RATE_LIMITED";

    public static final String ERROR_SERVER = "MODEL_SERVER_ERROR";

    public static final String ERROR_TIMEOUT = "MODEL_TIMEOUT";

    public static final String ERROR_NETWORK = "MODEL_NETWORK_ERROR";

    public static final String ERROR_BAD_REQUEST = "MODEL_BAD_REQUEST";

    public static final String ERROR_EMPTY_RESPONSE = "MODEL_EMPTY_RESPONSE";

    public static final String ERROR_PARSE = "MODEL_STREAM_PARSE_ERROR";

    private final ObjectMapper objectMapper;

    public VisionAnalysisResult streamChatCompletion(ModelChatRequest request, VisionModelProperties properties) {
        long start = System.currentTimeMillis();
        try {
            HttpClient httpClient = HttpClient.newBuilder()
                    .connectTimeout(properties.getConnectTimeout())
                    .build();

            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(chatCompletionUri(properties.getBaseUrl()))
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .timeout(properties.getRequestTimeout())
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(request), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<Stream<String>> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofLines());
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                log.warn(
                        "视觉模型调用失败 status={} requestId={} elapsedMs={}",
                        status,
                        requestId(response),
                        System.currentTimeMillis() - start
                );
                return httpFailure(status);
            }

            String content;
            try (Stream<String> lines = response.body()) {
                content = parseSseContent(lines);
            }

            if (!org.springframework.util.StringUtils.hasText(content)) {
                return VisionAnalysisResult.failure(ERROR_EMPTY_RESPONSE, "模型返回为空");
            }

            log.info("视觉模型调用成功 model={} elapsedMs={}", properties.getModel(), System.currentTimeMillis() - start);
            return VisionAnalysisResult.success(content);
        } catch (HttpTimeoutException e) {
            log.error("视觉模型调用超时 model={}", properties.getModel(), e);
            return VisionAnalysisResult.failure(ERROR_TIMEOUT, "请求超时");
        } catch (IOException e) {
            log.error("视觉模型网络异常 model={}", properties.getModel(), e);
            return VisionAnalysisResult.failure(ERROR_NETWORK, "网络异常");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("视觉模型调用被中断 model={}", properties.getModel(), e);
            return VisionAnalysisResult.failure(ERROR_NETWORK, "请求被中断");
        } catch (IllegalStateException e) {
            log.error("视觉模型 SSE 解析异常 model={}", properties.getModel(), e);
            return VisionAnalysisResult.failure(ERROR_PARSE, "流式响应解析失败");
        } catch (RuntimeException e) {
            log.error("视觉模型调用异常 model={}", properties.getModel(), e);
            return VisionAnalysisResult.failure(ERROR_NETWORK, "请求异常");
        }
    }

    public String parseSseContent(Stream<String> lines) {
        StringBuilder result = new StringBuilder();

        lines.filter(line -> line != null && !line.isBlank())
                .filter(line -> line.startsWith("data:"))
                .map(line -> line.substring("data:".length()).trim())
                .takeWhile(data -> !"[DONE]".equals(data))
                .forEach(data -> appendContent(result, data));

        return result.toString().trim();
    }

    private void appendContent(StringBuilder result, String data) {
        try {
            JsonNode content = objectMapper.readTree(data)
                    .path("choices")
                    .path(0)
                    .path("delta")
                    .path("content");
            if (content.isTextual()) {
                result.append(content.asText());
            }
        } catch (IOException e) {
            throw new IllegalStateException("解析视觉模型 SSE 数据失败", e);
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

    private VisionAnalysisResult httpFailure(int status) {
        return switch (status) {
            case 400 -> VisionAnalysisResult.failure(ERROR_BAD_REQUEST, "请求参数或图片格式错误");
            case 401 -> VisionAnalysisResult.failure(ERROR_AUTH, "API Key 无效");
            case 403 -> VisionAnalysisResult.failure(ERROR_FORBIDDEN, "权限或额度不可用");
            case 429 -> VisionAnalysisResult.failure(ERROR_RATE_LIMITED, "请求被限流");
            default -> {
                if (status >= 500) {
                    yield VisionAnalysisResult.failure(ERROR_SERVER, "服务异常");
                }
                yield VisionAnalysisResult.failure(ERROR_NETWORK, "请求失败");
            }
        };
    }
}
