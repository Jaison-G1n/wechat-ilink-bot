package com.example.ilinkbot.client;

import com.example.ilinkbot.config.ImageGenerationModelProperties;
import com.example.ilinkbot.model.image.generation.ImageGenerationSubmitResult;
import com.example.ilinkbot.model.image.generation.ImageGenerationTaskResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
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

    public static final String ERROR_TASK_CANCELED = "IMAGE_GENERATION_TASK_CANCELED";

    public static final String ERROR_TASK_UNKNOWN = "IMAGE_GENERATION_TASK_UNKNOWN";

    private final ObjectMapper objectMapper;

    public ImageGenerationSubmitResult submit(String prompt, ImageGenerationModelProperties properties) {
        return submit(prompt, null, properties);
    }

    public ImageGenerationSubmitResult submit(String prompt, String requestedSize, ImageGenerationModelProperties properties) {
        long start = System.currentTimeMillis();
        try {
            HttpClient httpClient = newHttpClient(properties.getConnectTimeout());
            String body = objectMapper.writeValueAsString(submitBody(prompt, requestedSize, properties));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.submitEndpoint()))
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .header("Content-Type", "application/json")
                    .header("X-DashScope-Async", "enable")
                    .timeout(properties.getConnectTimeout())
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn(
                        "生图任务提交失败 status={} requestId={} promptLength={} elapsedMs={}",
                        response.statusCode(),
                        requestId(response),
                        prompt.length(),
                        System.currentTimeMillis() - start
                );
                return ImageGenerationSubmitResult.failure(errorForStatus(response.statusCode()), safeErrorMessage(response.body()), requestId(response));
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode output = root.path("output");
            String taskId = output.path("task_id").asText("");
            String taskStatus = output.path("task_status").asText("");
            String requestId = root.path("request_id").asText(requestId(response));
            if (!StringUtils.hasText(taskId)) {
                return ImageGenerationSubmitResult.failure(ERROR_INVALID_RESPONSE, "missing task_id", requestId);
            }

            log.info("生图任务提交成功，taskId={}，requestId={}，promptLength={}", taskId, requestId, prompt.length());
            return ImageGenerationSubmitResult.success(taskId, taskStatus, requestId);
        } catch (HttpTimeoutException e) {
            log.error("生图任务提交超时 promptLength={}", prompt.length(), e);
            return ImageGenerationSubmitResult.failure(ERROR_TIMEOUT, "request timeout", null);
        } catch (IOException e) {
            log.error("生图任务提交网络异常 promptLength={}", prompt.length(), e);
            return ImageGenerationSubmitResult.failure(ERROR_NETWORK, "network error", null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("生图任务提交被中断 promptLength={}", prompt.length(), e);
            return ImageGenerationSubmitResult.failure(ERROR_NETWORK, "request interrupted", null);
        } catch (RuntimeException e) {
            log.error("生图任务提交异常 promptLength={}", prompt.length(), e);
            return ImageGenerationSubmitResult.failure(ERROR_INVALID_RESPONSE, "invalid response", null);
        }
    }

    public ImageGenerationTaskResult waitForCompletion(String taskId, ImageGenerationModelProperties properties) {
        long start = System.currentTimeMillis();
        long deadline = System.nanoTime() + properties.getTaskTimeout().toNanos();
        String lastStatus = "";

        while (System.nanoTime() < deadline) {
            ImageGenerationTaskResult current = queryTask(taskId, properties);
            if (!current.success() && isTerminalFailure(current.errorCode())) {
                return current;
            }

            String status = current.taskStatus();
            if (StringUtils.hasText(status) && !status.equals(lastStatus)) {
                log.info("生图任务状态变化，taskId={}，status={}", taskId, status);
                lastStatus = status;
            }

            if ("SUCCEEDED".equals(status)) {
                log.info("生图图片生成成功，taskId={}，elapsedMs={}", taskId, System.currentTimeMillis() - start);
                return current;
            }
            if ("FAILED".equals(status)) {
                return ImageGenerationTaskResult.failure(taskId, status, ERROR_TASK_FAILED, current.errorMessage(), current.requestId());
            }
            if ("CANCELED".equals(status)) {
                return ImageGenerationTaskResult.failure(taskId, status, ERROR_TASK_CANCELED, current.errorMessage(), current.requestId());
            }
            if ("UNKNOWN".equals(status)) {
                return ImageGenerationTaskResult.failure(taskId, status, ERROR_TASK_UNKNOWN, current.errorMessage(), current.requestId());
            }

            try {
                sleepUntilNextPoll(properties.getPollInterval(), deadline);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.error("生图任务轮询被中断，taskId={}", taskId, e);
                return ImageGenerationTaskResult.failure(taskId, status, ERROR_NETWORK, "task interrupted", current.requestId());
            }
        }

        return ImageGenerationTaskResult.failure(taskId, lastStatus, ERROR_TIMEOUT, "task timeout", null);
    }

    ImageGenerationTaskResult queryTask(String taskId, ImageGenerationModelProperties properties) {
        try {
            HttpClient httpClient = newHttpClient(properties.getConnectTimeout());
            String encodedTaskId = URLEncoder.encode(taskId, StandardCharsets.UTF_8);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.taskEndpoint(encodedTaskId)))
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .timeout(properties.getConnectTimeout())
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("生图任务查询失败 status={} requestId={} taskId={}", response.statusCode(), requestId(response), taskId);
                return ImageGenerationTaskResult.failure(taskId, null, errorForStatus(response.statusCode()), safeErrorMessage(response.body()), requestId(response));
            }

            return parseTaskResponse(taskId, response.body(), requestId(response));
        } catch (HttpTimeoutException e) {
            log.error("生图任务查询超时，taskId={}", taskId, e);
            return ImageGenerationTaskResult.failure(taskId, null, ERROR_TIMEOUT, "request timeout", null);
        } catch (IOException e) {
            log.error("生图任务查询网络异常，taskId={}", taskId, e);
            return ImageGenerationTaskResult.failure(taskId, null, ERROR_NETWORK, "network error", null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("生图任务查询被中断，taskId={}", taskId, e);
            return ImageGenerationTaskResult.failure(taskId, null, ERROR_NETWORK, "request interrupted", null);
        } catch (RuntimeException e) {
            log.error("生图任务查询响应异常，taskId={}", taskId, e);
            return ImageGenerationTaskResult.failure(taskId, null, ERROR_INVALID_RESPONSE, "invalid response", null);
        }
    }

    private ImageGenerationTaskResult parseTaskResponse(String fallbackTaskId, String body, String headerRequestId) throws IOException {
        JsonNode root = objectMapper.readTree(body);
        JsonNode output = root.path("output");
        String taskId = output.path("task_id").asText(fallbackTaskId);
        String status = output.path("task_status").asText("");
        String requestId = root.path("request_id").asText(headerRequestId);

        if ("SUCCEEDED".equals(status)) {
            List<String> urls = imageUrls(output.path("results"));
            if (urls.isEmpty()) {
                return ImageGenerationTaskResult.failure(taskId, status, ERROR_INVALID_RESPONSE, "missing image url", requestId);
            }
            return ImageGenerationTaskResult.success(taskId, status, urls, requestId);
        }

        if ("PENDING".equals(status) || "RUNNING".equals(status)) {
            return ImageGenerationTaskResult.success(taskId, status, List.of(), requestId);
        }

        String errorCode = output.path("code").asText("");
        String errorMessage = output.path("message").asText("");
        if (!StringUtils.hasText(errorMessage)) {
            errorMessage = root.path("message").asText("");
        }
        return ImageGenerationTaskResult.failure(taskId, status, taskError(status, errorCode), safeErrorMessage(errorMessage), requestId);
    }

    private ObjectNode submitBody(String prompt, String requestedSize, ImageGenerationModelProperties properties) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", properties.getModel());

        ObjectNode input = root.putObject("input");
        input.put("prompt", prompt);
        String negativePrompt = properties.normalizedNegativePrompt();
        if (StringUtils.hasText(negativePrompt)) {
            input.put("negative_prompt", negativePrompt);
        }

        ObjectNode parameters = root.putObject("parameters");
        parameters.put("style", properties.getDefaultStyle());
        parameters.put("size", sizeOrDefault(requestedSize, properties));
        parameters.put("n", properties.getDefaultCount());
        return root;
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

    private List<String> imageUrls(JsonNode results) {
        List<String> urls = new ArrayList<>();
        if (!results.isArray()) {
            return urls;
        }
        for (JsonNode result : results) {
            String url = result.path("url").asText("");
            if (StringUtils.hasText(url)) {
                urls.add(url);
            }
        }
        return urls;
    }

    private void sleepUntilNextPoll(Duration pollInterval, long deadline) throws InterruptedException {
        long remainingNanos = deadline - System.nanoTime();
        if (remainingNanos <= 0) {
            return;
        }
        long sleepMillis = Math.min(pollInterval.toMillis(), Duration.ofNanos(remainingNanos).toMillis());
        if (sleepMillis <= 0) {
            sleepMillis = 1;
        }
        Thread.sleep(sleepMillis);
    }

    private HttpClient newHttpClient(Duration connectTimeout) {
        return HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
    }

    private boolean isTerminalFailure(String errorCode) {
        return ERROR_BAD_REQUEST.equals(errorCode)
                || ERROR_AUTH.equals(errorCode)
                || ERROR_FORBIDDEN.equals(errorCode)
                || ERROR_NOT_FOUND.equals(errorCode)
                || ERROR_RATE_LIMITED.equals(errorCode)
                || ERROR_SERVER.equals(errorCode)
                || ERROR_NETWORK.equals(errorCode)
                || ERROR_INVALID_RESPONSE.equals(errorCode);
    }

    private String taskError(String status, String errorCode) {
        if (StringUtils.hasText(errorCode)) {
            return errorCode;
        }
        if ("FAILED".equals(status)) {
            return ERROR_TASK_FAILED;
        }
        if ("CANCELED".equals(status)) {
            return ERROR_TASK_CANCELED;
        }
        return ERROR_TASK_UNKNOWN;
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
