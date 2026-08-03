package com.example.ilinkbot.client;

import com.example.ilinkbot.config.ImageGenerationModelProperties;
import com.example.ilinkbot.model.image.generation.ImageGenerationTaskResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 调用百炼 qwen-image 系列文生图同步接口（multimodal-generation/generation）。
 * 当前账号与 qwen-image-2.0-pro 不支持异步任务接口（X-DashScope-Async 会返回 AccessDenied），
 * 因此采用同步生成：一次请求直接返回图片 URL。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImageGenerationModelClient {

    public static final String ERROR_BAD_REQUEST = "IMAGE_GENERATION_BAD_REQUEST";

    public static final String ERROR_AUTH = "IMAGE_GENERATION_AUTH_FAILED";

    public static final String ERROR_FORBIDDEN = "IMAGE_GENERATION_FORBIDDEN";

    public static final String ERROR_NOT_FOUND = "IMAGE_GENERATION_ENDPOINT_NOT_FOUND";

    public static final String ERROR_RATE_LIMITED = "IMAGE_GENERATION_RATE_LIMITED";

    public static final String ERROR_SERVER = "IMAGE_GENERATION_SERVER_ERROR";

    public static final String ERROR_NETWORK = "IMAGE_GENERATION_NETWORK_ERROR";

    public static final String ERROR_TIMEOUT = "IMAGE_GENERATION_TIMEOUT";

    public static final String ERROR_INVALID_RESPONSE = "IMAGE_GENERATION_INVALID_RESPONSE";

    public static final String ERROR_TASK_FAILED = "IMAGE_GENERATION_TASK_FAILED";

    private static final int MAX_ATTEMPTS = 3;

    private static final long RATE_LIMIT_BACKOFF_MS = 30_000L;

    private static final long RATE_LIMIT_BACKOFF_RETRY_MS = 60_000L;

    private static final long SERVER_BACKOFF_MS = 2_000L;

    private static final long SERVER_BACKOFF_RETRY_MS = 4_000L;

    private final ObjectMapper objectMapper;

    /**
     * 同步文生图：一次请求直接返回图片 URL。
     * 生成的图片链接有效期约 24 小时，调用方拿到后需尽快下载。
     */
    public ImageGenerationTaskResult generate(String prompt, String requestedSize, ImageGenerationModelProperties properties) {
        long start = System.currentTimeMillis();
        for (int attempt = 1; ; attempt++) {
            ImageGenerationTaskResult result = generateOnce(prompt, requestedSize, properties, start);
            if (result.success() || attempt >= MAX_ATTEMPTS || !isRetryable(result.errorCode())) {
                return result;
            }
            boolean rateLimited = ERROR_RATE_LIMITED.equals(result.errorCode());
            long backoff = rateLimited ? rateLimitBackoffMillis(attempt) : serverBackoffMillis(attempt);
            log.warn("生图请求可重试失败 errorCode={} 第{}/{}次重试 backoff={}ms 原因={}",
                    result.errorCode(), attempt, MAX_ATTEMPTS, backoff, result.errorMessage());
            sleepQuietly(backoff);
        }
    }

    private ImageGenerationTaskResult generateOnce(String prompt, String requestedSize,
            ImageGenerationModelProperties properties, long start) {
        try {
            HttpClient httpClient = newHttpClient(properties.getConnectTimeout());
            String body = objectMapper.writeValueAsString(generationBody(prompt, requestedSize, properties));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.submitEndpoint()))
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .header("Content-Type", "application/json")
                    // 同步生成耗时较长（通常 10s-60s），复用 task-timeout 作为请求超时。
                    .timeout(properties.getTaskTimeout())
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            String headerRequestId = requestId(response);
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("生图请求失败 status={} requestId={} promptLength={} elapsedMs={}",
                        response.statusCode(), headerRequestId, prompt.length(), System.currentTimeMillis() - start);
                return ImageGenerationTaskResult.failure(
                        headerRequestId, null, errorForStatus(response.statusCode()),
                        safeErrorMessage(response.body()), headerRequestId);
            }

            ImageGenerationTaskResult result = parseGenerationResponse(response.body(), headerRequestId);
            log.info("生图请求完成 model={} requestId={} imageCount={} elapsedMs={}",
                    properties.getModel(), result.requestId(),
                    result.imageUrls() == null ? 0 : result.imageUrls().size(),
                    System.currentTimeMillis() - start);
            return result;
        } catch (HttpTimeoutException e) {
            log.error("生图请求超时 promptLength={} timeout={}", prompt.length(), properties.getTaskTimeout(), e);
            return ImageGenerationTaskResult.failure(null, null, ERROR_TIMEOUT, "request timeout", null);
        } catch (IOException e) {
            log.error("生图请求网络异常 promptLength={}", prompt.length(), e);
            return ImageGenerationTaskResult.failure(null, null, ERROR_NETWORK, "network error", null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("生图请求被中断 promptLength={}", prompt.length(), e);
            return ImageGenerationTaskResult.failure(null, null, ERROR_NETWORK, "request interrupted", null);
        } catch (RuntimeException e) {
            log.error("生图请求异常 promptLength={}", prompt.length(), e);
            return ImageGenerationTaskResult.failure(null, null, ERROR_INVALID_RESPONSE, "invalid response", null);
        }
    }

    /** 限流（429）和 5xx 服务端错误属于瞬时失败，值得重试；参数错误、鉴权和超时不做重试。 */
    boolean isRetryable(String errorCode) {
        return ERROR_RATE_LIMITED.equals(errorCode) || ERROR_SERVER.equals(errorCode);
    }

    /** 限流（429/Throttling.RateQuota）通常按分钟窗口计数，需要等较久才能恢复。 */
    long rateLimitBackoffMillis(int attempt) {
        return attempt == 1 ? RATE_LIMIT_BACKOFF_MS : RATE_LIMIT_BACKOFF_RETRY_MS;
    }

    /** 5xx 服务端错误一般恢复较快，短暂退避即可。 */
    long serverBackoffMillis(int attempt) {
        return attempt == 1 ? SERVER_BACKOFF_MS : SERVER_BACKOFF_RETRY_MS;
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** qwen-image 同步接口请求体（multimodal-generation/generation）。 */
    private ObjectNode generationBody(String prompt, String requestedSize, ImageGenerationModelProperties properties) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", properties.getModel());

        ObjectNode input = root.putObject("input");
        ObjectNode message = input.putArray("messages").addObject();
        message.put("role", "user");
        message.putArray("content").addObject().put("text", prompt);

        ObjectNode parameters = root.putObject("parameters");
        String negativePrompt = properties.normalizedNegativePrompt();
        if (StringUtils.hasText(negativePrompt)) {
            parameters.put("negative_prompt", negativePrompt);
        }
        parameters.put("size", sizeOrDefault(requestedSize, properties));
        parameters.put("n", properties.getDefaultCount());
        // 关闭提示词智能改写，保持业务侧构造的提示词原样执行。
        parameters.put("prompt_extend", false);
        parameters.put("watermark", false);
        return root;
    }

    private ImageGenerationTaskResult parseGenerationResponse(String body, String headerRequestId) throws IOException {
        JsonNode root = objectMapper.readTree(body);
        String requestId = root.path("request_id").asText(headerRequestId);
        JsonNode output = root.path("output");
        if (output.isMissingNode() || output.isNull()) {
            String code = root.path("code").asText("");
            String message = root.path("message").asText("");
            return ImageGenerationTaskResult.failure(requestId, null,
                    StringUtils.hasText(code) ? code : ERROR_TASK_FAILED, safeErrorMessage(message), requestId);
        }
        List<String> urls = imageUrls(output.path("choices"));
        if (urls.isEmpty()) {
            return ImageGenerationTaskResult.failure(requestId, null, ERROR_INVALID_RESPONSE, "missing image url", requestId);
        }
        return ImageGenerationTaskResult.success(requestId, "SUCCEEDED", urls, requestId);
    }

    private String sizeOrDefault(String requestedSize, ImageGenerationModelProperties properties) {
        if (!StringUtils.hasText(requestedSize)) {
            return properties.getDefaultSize();
        }
        return switch (requestedSize) {
            case "1024*1024", "720*1280", "768*1152", "1280*720" -> requestedSize;
            default -> properties.getDefaultSize();
        };
    }

    private List<String> imageUrls(JsonNode choices) {
        List<String> urls = new ArrayList<>();
        if (!choices.isArray()) {
            return urls;
        }
        for (JsonNode choice : choices) {
            JsonNode content = choice.path("message").path("content");
            if (!content.isArray()) {
                continue;
            }
            for (JsonNode item : content) {
                String url = item.path("image").asText("");
                if (StringUtils.hasText(url)) {
                    urls.add(url);
                }
            }
        }
        return urls;
    }

    private HttpClient newHttpClient(Duration connectTimeout) {
        return HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
    }

    private String errorForStatus(int status) {
        return switch (status) {
            case 400 -> ERROR_BAD_REQUEST;
            case 401 -> ERROR_AUTH;
            case 403 -> ERROR_FORBIDDEN;
            case 404 -> ERROR_NOT_FOUND;
            case 429 -> ERROR_RATE_LIMITED;
            default -> status >= 500 ? ERROR_SERVER : ERROR_NETWORK;
        };
    }

    private String safeErrorMessage(String body) {
        if (!StringUtils.hasText(body)) {
            return "";
        }
        String trimmed = body.trim();
        return trimmed.length() > 200 ? trimmed.substring(0, 200) : trimmed;
    }

    private String requestId(HttpResponse<?> response) {
        return response.headers()
                .firstValue("x-request-id")
                .or(() -> response.headers().firstValue("X-Request-Id"))
                .orElse("unknown");
    }
}
