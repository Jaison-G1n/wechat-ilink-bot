package com.example.ilinkbot.config;

import jakarta.annotation.PostConstruct;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

@Data
@Validated
@ConfigurationProperties(prefix = "image-generation.model")
public class ImageGenerationModelProperties {

    private static final List<String> SUPPORTED_SIZES = List.of("1024*1024", "720*1280", "768*1152", "1280*720");

    private boolean enabled = true;

    private String apiKey;

    private String workspaceHost;

    private String model = "wanx-v1";

    private String submitPath = "/api/v1/services/aigc/text2image/image-synthesis";

    private String taskPathPrefix = "/api/v1/tasks/";

    private Duration pollInterval = Duration.ofSeconds(2);

    private Duration taskTimeout = Duration.ofSeconds(120);

    private Duration connectTimeout = Duration.ofSeconds(10);

    private Duration downloadTimeout = Duration.ofSeconds(30);

    private String defaultStyle = "<auto>";

    private String defaultSize = "1024*1024";

    private int defaultCount = 1;

    private String defaultNegativePrompt = "低质量，模糊，畸形，错误比例，多余肢体，文字水印";

    private int maxPromptLength = 800;

    private int maxNegativePromptLength = 500;

    private long maxDownloadSizeBytes = 20 * 1024 * 1024;

    private int maxConcurrentJobs = 1;

    private int queueCapacity = 10;

    private List<String> commandPrefixes = List.of("生图：", "生图:", "生成图片：", "生成图片:", "/draw ");

    @PostConstruct
    public void validateWhenEnabled() {
        if (!enabled) {
            return;
        }

        requireText(apiKey, "image-generation.model.api-key must not be blank when image generation is enabled");
        requireText(workspaceHost, "image-generation.model.workspace-host must not be blank when image generation is enabled");
        requireRootWorkspaceHost(workspaceHost);
        requireText(model, "image-generation.model.model must not be blank when image generation is enabled");
        requireText(submitPath, "image-generation.model.submit-path must not be blank when image generation is enabled");
        requireText(taskPathPrefix, "image-generation.model.task-path-prefix must not be blank when image generation is enabled");
        if (pollInterval == null || pollInterval.isZero() || pollInterval.isNegative()) {
            throw new IllegalStateException("image-generation.model.poll-interval must be greater than 0");
        }
        if (taskTimeout == null || taskTimeout.compareTo(pollInterval) <= 0) {
            throw new IllegalStateException("image-generation.model.task-timeout must be greater than poll-interval");
        }
        if (defaultCount != 1) {
            throw new IllegalStateException("image-generation.model.default-count must be 1");
        }
        if (!SUPPORTED_SIZES.contains(defaultSize)) {
            throw new IllegalStateException("image-generation.model.default-size is not supported by the configured image generation model");
        }
        if (maxConcurrentJobs <= 0) {
            throw new IllegalStateException("image-generation.model.max-concurrent-jobs must be greater than 0");
        }
        if (queueCapacity < 0) {
            throw new IllegalStateException("image-generation.model.queue-capacity must not be negative");
        }
    }

    public String submitEndpoint() {
        return normalizeHost(workspaceHost) + submitPath;
    }

    public String taskEndpoint(String encodedTaskId) {
        return normalizeHost(workspaceHost) + taskPathPrefix + encodedTaskId;
    }

    public String normalizedNegativePrompt() {
        if (!StringUtils.hasText(defaultNegativePrompt)) {
            return "";
        }
        String trimmed = defaultNegativePrompt.trim();
        if (trimmed.length() <= maxNegativePromptLength) {
            return trimmed;
        }
        return trimmed.substring(0, maxNegativePromptLength);
    }

    private String normalizeHost(String host) {
        return host.replaceAll("/+$", "");
    }

    private void requireText(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalStateException(message);
        }
    }

    private void requireRootWorkspaceHost(String host) {
        URI uri = URI.create(host);
        String path = uri.getPath();
        if (StringUtils.hasText(path) && !"/".equals(path)) {
            throw new IllegalStateException("image-generation.model.workspace-host must be the workspace root host");
        }
    }
}
