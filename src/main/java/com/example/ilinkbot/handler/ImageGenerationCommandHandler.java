package com.example.ilinkbot.handler;

import com.example.ilinkbot.config.ImageGenerationModelProperties;
import com.example.ilinkbot.intent.ImageGenerationIntent;
import com.example.ilinkbot.intent.ImageGenerationIntentDetector;
import com.example.ilinkbot.interaction.ProcessingKind;
import com.example.ilinkbot.model.image.generation.ImageGenerationResult;
import com.example.ilinkbot.service.image.ImageGenerationService;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
public class ImageGenerationCommandHandler {

    private static final String EMPTY_PROMPT_REPLY = """
            \u8bf7\u5728\u201c\u751f\u56fe\uff1a\u201d\u540e\u9762\u5199\u4e0a\u4f60\u60f3\u751f\u6210\u7684\u753b\u9762\uff0c\u4f8b\u5982\uff1a
            \u751f\u56fe\uff1a\u4e00\u53ea\u7a7f\u7740\u5b87\u822a\u670d\u7684\u6a58\u732b\u7ad9\u5728\u6708\u7403\u4e0a
            """;

    private static final String PROMPT_TOO_LONG_REPLY = "\u4f60\u7684\u56fe\u7247\u63cf\u8ff0\u6709\u70b9\u957f\uff0c\u53ef\u4ee5\u7cbe\u7b80\u5230 800 \u5b57\u4ee5\u5185\u518d\u8bd5\u4e00\u6b21\u3002";

    private static final String BUSY_REPLY = "\u73b0\u5728\u7684\u751f\u56fe\u4efb\u52a1\u6709\u70b9\u591a\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5\u4e00\u6b21\u3002";

    private static final String DISABLED_REPLY = "\u56fe\u7247\u751f\u6210\u529f\u80fd\u6682\u65f6\u6ca1\u6709\u5f00\u542f\u3002";

    private static final String IMAGE_GENERATION_NOTICE = "\u6b63\u5728\u751f\u56fe\u4e2d\uff0c\u8bf7\u7a0d\u7b49\u4e00\u4e0b\u3002";

    private final ImageGenerationService imageGenerationService;

    private final ImageGenerationIntentDetector intentDetector;

    private final ImageGenerationModelProperties properties;

    private final WechatInteractionService wechatInteractionService;

    private final ThreadPoolTaskExecutor executor;

    @Autowired
    public ImageGenerationCommandHandler(
            ImageGenerationService imageGenerationService,
            ImageGenerationIntentDetector intentDetector,
            ImageGenerationModelProperties properties,
            WechatInteractionService wechatInteractionService,
            @Qualifier("imageGenerationExecutor") ThreadPoolTaskExecutor executor
    ) {
        this.imageGenerationService = imageGenerationService;
        this.intentDetector = intentDetector;
        this.properties = properties;
        this.wechatInteractionService = wechatInteractionService;
        this.executor = executor;
    }

    public ImageGenerationCommandHandler(
            ImageGenerationService imageGenerationService,
            ImageGenerationIntentDetector intentDetector,
            ImageGenerationModelProperties properties,
            ThreadPoolTaskExecutor executor
    ) {
        this(imageGenerationService, intentDetector, properties, null, executor);
    }

    public boolean supports(String text) {
        return intentDetector.supports(text);
    }

    public boolean supports(String userId, String text) {
        return intentDetector.supports(userId, text);
    }

    public ImageGenerationResult handle(String userId, String text) {
        Optional<ImageGenerationIntent> intent = intentDetector.detect(userId, text);
        if (intent.isEmpty()) {
            return new ImageGenerationResult(false, "");
        }

        return handle(userId, intent.get());
    }

    public ImageGenerationResult handle(String userId, ImageGenerationIntent intent) {
        String prompt = intent.prompt();
        if (!StringUtils.hasText(prompt)) {
            return new ImageGenerationResult(false, EMPTY_PROMPT_REPLY.strip());
        }
        if (prompt.length() > properties.getMaxPromptLength()) {
            return new ImageGenerationResult(false, PROMPT_TOO_LONG_REPLY);
        }
        if (!properties.isEnabled()) {
            return new ImageGenerationResult(false, DISABLED_REPLY);
        }

        try {
            executor.execute(() -> imageGenerationService.generateAndSend(userId, prompt, intent.size()));
            log.info("Image generation task submitted userId={} promptLength={} queueSize={}", userId, prompt.length(), queueSize());
            return new ImageGenerationResult(true, processingNotice(ProcessingKind.IMAGE_GENERATION));
        } catch (RejectedExecutionException e) {
            log.warn("Image generation queue is full userId={} promptLength={}", userId, prompt.length());
            return new ImageGenerationResult(false, BUSY_REPLY);
        }
    }

    private int queueSize() {
        if (executor.getThreadPoolExecutor() == null) {
            return 0;
        }
        return executor.getThreadPoolExecutor().getQueue().size();
    }

    private String processingNotice(ProcessingKind kind) {
        if (wechatInteractionService == null) {
            return IMAGE_GENERATION_NOTICE;
        }
        return wechatInteractionService.processingNotice(kind);
    }
}
