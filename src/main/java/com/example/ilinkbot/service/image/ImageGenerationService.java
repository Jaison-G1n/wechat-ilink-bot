package com.example.ilinkbot.service.image;

import com.example.ilinkbot.client.ImageGenerationModelClient;
import com.example.ilinkbot.config.ImageGenerationModelProperties;
import com.example.ilinkbot.model.image.generation.GeneratedImage;
import com.example.ilinkbot.model.image.generation.GeneratedImageResult;
import com.example.ilinkbot.model.image.generation.ImageGenerationSubmitResult;
import com.example.ilinkbot.model.image.generation.ImageGenerationTaskResult;
import com.example.ilinkbot.service.wechat.WechatImageSendService;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class ImageGenerationService {

    private static final String SERVICE_UNAVAILABLE_REPLY = "\u56fe\u7247\u751f\u6210\u670d\u52a1\u6682\u65f6\u4e0d\u53ef\u7528\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5\u3002";

    private static final String TOO_BUSY_REPLY = "\u73b0\u5728\u751f\u6210\u56fe\u7247\u7684\u4eba\u6709\u70b9\u591a\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5\u4e00\u6b21\u3002";

    private static final String TASK_TIMEOUT_REPLY = "\u8fd9\u5f20\u56fe\u7247\u751f\u6210\u5f97\u6709\u70b9\u4e45\uff0c\u672c\u6b21\u6ca1\u6709\u5b8c\u6210\uff0c\u53ef\u4ee5\u7a0d\u540e\u91cd\u65b0\u8bd5\u4e00\u6b21\u3002";

    private static final String BAD_REQUEST_REPLY = "\u8fd9\u4e2a\u56fe\u7247\u8bf7\u6c42\u6682\u65f6\u65e0\u6cd5\u751f\u6210\uff0c\u53ef\u4ee5\u6362\u4e00\u79cd\u63cf\u8ff0\u540e\u518d\u8bd5\u3002";

    private static final String GENERATION_FAILED_REPLY = "\u56fe\u7247\u6682\u65f6\u6ca1\u6709\u751f\u6210\u6210\u529f\uff0c\u53ef\u4ee5\u7a0d\u540e\u518d\u8bd5\u4e00\u6b21\u3002";

    static final String ERROR_INVALID_URL = "GENERATED_IMAGE_INVALID_URL";
    static final String ERROR_DOWNLOAD_FAILED = "GENERATED_IMAGE_DOWNLOAD_FAILED";
    static final String ERROR_TOO_LARGE = "GENERATED_IMAGE_TOO_LARGE";
    static final String ERROR_INVALID_IMAGE = "GENERATED_IMAGE_INVALID_IMAGE";
    static final String ERROR_SERVICE_DISABLED = "IMAGE_GENERATION_DISABLED";
    static final String ERROR_PROMPT_REQUIRED = "IMAGE_GENERATION_PROMPT_REQUIRED";

    private final ImageGenerationModelClient imageGenerationModelClient;

    private final WechatImageSendService wechatImageSendService;

    private final ImageGenerationModelProperties properties;

    private final WechatInteractionService wechatInteractionService;

    @Autowired
    public ImageGenerationService(
            ImageGenerationModelClient imageGenerationModelClient,
            WechatImageSendService wechatImageSendService,
            ImageGenerationModelProperties properties,
            WechatInteractionService wechatInteractionService
    ) {
        this.imageGenerationModelClient = imageGenerationModelClient;
        this.wechatImageSendService = wechatImageSendService;
        this.properties = properties;
        this.wechatInteractionService = wechatInteractionService;
    }

    public ImageGenerationService(
            ImageGenerationModelClient imageGenerationModelClient,
            WechatImageSendService wechatImageSendService,
            ImageGenerationModelProperties properties
    ) {
        this(imageGenerationModelClient, wechatImageSendService, properties, null);
    }

    public void generateAndSend(String userId, String prompt) {
        generateAndSend(userId, prompt, null);
    }

    public void generateAndSend(String userId, String prompt, String requestedSize) {
        startTyping(userId);
        try {
            doGenerateAndSend(userId, prompt, requestedSize);
        } finally {
            stopTyping(userId);
        }
    }

    /**
     * 只调用生图模型并下载结果，不发送微信消息。
     * <p>草稿图片自动生成流程需要拿到图片字节后保存到本地媒体存储，
     * 因此不能复用 {@link #generateAndSend(String, String, String)} 的发送逻辑。</p>
     */
    public GeneratedImageResult generateImage(String prompt, String requestedSize) {
        long start = System.currentTimeMillis();
        if (!properties.isEnabled()) {
            return GeneratedImageResult.failure(ERROR_SERVICE_DISABLED, "image generation is disabled");
        }
        if (!StringUtils.hasText(prompt)) {
            return GeneratedImageResult.failure(ERROR_PROMPT_REQUIRED, "image prompt is required");
        }

        ImageGenerationSubmitResult submit = imageGenerationModelClient.submit(prompt, requestedSize, properties);
        if (submit == null || !submit.success()) {
            return GeneratedImageResult.failure(
                    submit == null ? ImageGenerationModelClient.ERROR_INVALID_RESPONSE : submit.errorCode(),
                    submit == null ? "image generation submit returned empty result" : submit.errorMessage());
        }

        ImageGenerationTaskResult task = imageGenerationModelClient.waitForCompletion(submit.taskId(), properties);
        if (task == null || !task.success() || task.imageUrls() == null || task.imageUrls().isEmpty()) {
            return GeneratedImageResult.failure(
                    task == null ? ImageGenerationModelClient.ERROR_INVALID_RESPONSE : task.errorCode(),
                    task == null ? "image generation task returned empty result" : task.errorMessage());
        }

        GeneratedImageResult imageResult = downloadGeneratedImage(task.imageUrls().getFirst(), properties);
        if (imageResult.success()) {
            log.info("image generation download completed model={} taskId={} elapsedMs={}",
                    properties.getModel(), submit.taskId(), System.currentTimeMillis() - start);
        }
        return imageResult;
    }

    private void doGenerateAndSend(String userId, String prompt, String requestedSize) {
        long start = System.currentTimeMillis();
        GeneratedImageResult imageResult = generateImage(prompt, requestedSize);
        if (!imageResult.success()) {
            wechatImageSendService.sendText(userId, mapFailureMessage(imageResult.errorCode()));
            return;
        }

        boolean sent = wechatImageSendService.sendImage(userId, imageResult.image());
        if (!sent) {
            wechatImageSendService.sendText(
                    userId,
                    "\u56fe\u7247\u5df2\u7ecf\u751f\u6210\u6210\u529f\uff0c\u4f46\u56fe\u7247\u53d1\u9001\u6682\u65f6\u5931\u8d25\u3002\n\u4e34\u65f6\u67e5\u770b\u5730\u5740\uff1a" + imageResult.image().sourceUrl()
            );
            return;
        }

        log.info("Image generation flow completed userId={} elapsedMs={}", userId, System.currentTimeMillis() - start);
    }

    private String mapFailureMessage(String errorCode) {
        if (ImageGenerationModelClient.ERROR_AUTH.equals(errorCode) || ImageGenerationModelClient.ERROR_FORBIDDEN.equals(errorCode)) {
            return SERVICE_UNAVAILABLE_REPLY;
        }
        if (ImageGenerationModelClient.ERROR_RATE_LIMITED.equals(errorCode)) {
            return TOO_BUSY_REPLY;
        }
        if (ImageGenerationModelClient.ERROR_TIMEOUT.equals(errorCode)) {
            return TASK_TIMEOUT_REPLY;
        }
        if (ImageGenerationModelClient.ERROR_BAD_REQUEST.equals(errorCode) || ImageGenerationModelClient.ERROR_TASK_FAILED.equals(errorCode)) {
            return BAD_REQUEST_REPLY;
        }
        return GENERATION_FAILED_REPLY;
    }

    private void startTyping(String userId) {
        if (wechatInteractionService != null) {
            wechatInteractionService.startTyping(userId);
        }
    }

    private void stopTyping(String userId) {
        if (wechatInteractionService != null) {
            wechatInteractionService.stopTyping(userId);
        }
    }

    GeneratedImageResult downloadGeneratedImage(String imageUrl, ImageGenerationModelProperties properties) {
        URI uri;
        try {
            uri = URI.create(imageUrl);
        } catch (RuntimeException e) {
            return GeneratedImageResult.failure(ERROR_INVALID_URL, "invalid image url");
        }
        if (!isAllowedImageUri(uri)) {
            return GeneratedImageResult.failure(ERROR_INVALID_URL, "image url must be https");
        }
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(properties.getConnectTimeout()).build();
            HttpRequest request = HttpRequest.newBuilder().uri(uri).timeout(properties.getDownloadTimeout()).GET().build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return GeneratedImageResult.failure(ERROR_DOWNLOAD_FAILED, "download failed");
            }
            byte[] bytes;
            try (InputStream input = response.body()) {
                bytes = readLimited(input, properties.getMaxDownloadSizeBytes());
            }
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) {
                return GeneratedImageResult.failure(ERROR_INVALID_IMAGE, "not an image");
            }
            String format = normalizeFormat(detectFormat(bytes));
            String mimeType = toMimeType(format);
            if (mimeType == null) {
                return GeneratedImageResult.failure(ERROR_INVALID_IMAGE, "unsupported image format");
            }
            return GeneratedImageResult.success(new GeneratedImage(bytes, format, mimeType, image.getWidth(), image.getHeight(), bytes.length, imageUrl));
        } catch (ImageTooLargeException e) {
            return GeneratedImageResult.failure(ERROR_TOO_LARGE, "image too large");
        } catch (HttpTimeoutException e) {
            log.error("生成图片下载超时", e);
            return GeneratedImageResult.failure(ERROR_DOWNLOAD_FAILED, "download timeout");
        } catch (IOException e) {
            log.error("生成图片下载失败", e);
            return GeneratedImageResult.failure(ERROR_DOWNLOAD_FAILED, "download failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("生成图片下载被中断", e);
            return GeneratedImageResult.failure(ERROR_DOWNLOAD_FAILED, "download interrupted");
        } catch (RuntimeException e) {
            log.error("生成图片处理失败", e);
            return GeneratedImageResult.failure(ERROR_INVALID_IMAGE, "invalid image");
        }
    }

    private boolean isAllowedImageUri(URI uri) {
        return "https".equalsIgnoreCase(uri.getScheme())
                || ("http".equalsIgnoreCase(uri.getScheme()) && isLoopbackHost(uri.getHost()));
    }

    private boolean isLoopbackHost(String host) {
        return "127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host) || "::1".equals(host);
    }

    private byte[] readLimited(InputStream input, long maxBytes) throws IOException {
        byte[] buffer = new byte[8192];
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        long total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) throw new ImageTooLargeException();
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private String detectFormat(byte[] bytes) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (input == null) return "unknown";
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            return readers.hasNext() ? readers.next().getFormatName() : "unknown";
        }
    }

    private String normalizeFormat(String format) {
        String normalized = format == null ? "unknown" : format.trim().toLowerCase();
        return "jpeg".equals(normalized) ? "jpg" : normalized;
    }

    private String toMimeType(String format) {
        return switch (format) {
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            default -> null;
        };
    }

    private static class ImageTooLargeException extends IOException {
    }
}
