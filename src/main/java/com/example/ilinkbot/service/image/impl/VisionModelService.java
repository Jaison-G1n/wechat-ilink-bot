package com.example.ilinkbot.service.image.impl;

import com.example.ilinkbot.client.VisionModelClient;
import com.example.ilinkbot.config.VisionModelProperties;
import com.example.ilinkbot.model.image.ImagePayload;
import com.example.ilinkbot.model.image.VisionAnalysisResult;
import com.example.ilinkbot.model.multimodal.ModelChatRequest;
import com.example.ilinkbot.model.multimodal.ModelMessage;
import com.example.ilinkbot.model.multimodal.ModelMessageContent;
import com.example.ilinkbot.model.multimodal.ModelStreamOptions;
import com.example.ilinkbot.service.image.VisionService;
import jakarta.annotation.PostConstruct;
import java.util.Base64;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class VisionModelService implements VisionService {

    public static final String ERROR_DISABLED = "VISION_DISABLED";

    public static final String ERROR_INVALID_IMAGE = "INVALID_IMAGE";

    public static final String ERROR_IMAGE_TOO_LARGE_FOR_VISION = "IMAGE_TOO_LARGE_FOR_VISION";

    private static final double MAX_ASPECT_RATIO = 200.0;

    private final VisionModelProperties properties;

    private final VisionModelClient visionModelClient;

    @PostConstruct
    public void validateConfiguration() {
        if (!properties.isEnabled()) {
            return;
        }

        if (!StringUtils.hasText(properties.getApiKey())) {
            throw new IllegalStateException("vision.model.api-key must not be blank when vision is enabled");
        }
        if (!StringUtils.hasText(properties.getBaseUrl())) {
            throw new IllegalStateException("vision.model.base-url must not be blank when vision is enabled");
        }
        if (!StringUtils.hasText(properties.getModel())) {
            throw new IllegalStateException("vision.model.model must not be blank when vision is enabled");
        }
    }

    @Override
    public VisionAnalysisResult analyzeImage(ImagePayload image, String prompt) {
        long start = System.currentTimeMillis();
        if (!properties.isEnabled()) {
            return VisionAnalysisResult.failure(ERROR_DISABLED, "图片理解服务未开启");
        }

        VisionAnalysisResult imageValidation = validateImage(image);
        if (!imageValidation.success()) {
            return imageValidation;
        }

        String base64 = Base64.getEncoder().encodeToString(image.bytes());
        if (base64.length() >= properties.getMaxBase64Length()) {
            log.warn(
                    "图片 Base64 超过视觉模型限制 format={} size={} base64Length={} width={} height={} maxBase64Length={}",
                    image.format(),
                    image.size(),
                    base64.length(),
                    image.width(),
                    image.height(),
                    properties.getMaxBase64Length()
            );
            return VisionAnalysisResult.failure(ERROR_IMAGE_TOO_LARGE_FOR_VISION, "图片转换后过大");
        }

        String dataUrl = "data:" + image.mimeType() + ";base64," + base64;
        ModelChatRequest request = buildRequest(dataUrl, StringUtils.hasText(prompt) ? prompt : properties.getPrompt());
        VisionAnalysisResult result = visionModelClient.streamChatCompletion(request, properties);
        if (result.success()) {
            String content = truncateReply(result.content());
            log.info(
                    "图片视觉分析成功，model={}，format={}，size={}，width={}，height={}，replyLength={}，elapsedMs={}",
                    properties.getModel(),
                    image.format(),
                    image.size(),
                    image.width(),
                    image.height(),
                    content.length(),
                    System.currentTimeMillis() - start
            );
            return VisionAnalysisResult.success(content);
        }
        return result;
    }

    private VisionAnalysisResult validateImage(ImagePayload image) {
        if (image == null || image.bytes() == null || image.bytes().length == 0) {
            return VisionAnalysisResult.failure(ERROR_INVALID_IMAGE, "图片内容为空");
        }
        if (!StringUtils.hasText(image.mimeType())) {
            return VisionAnalysisResult.failure(ERROR_INVALID_IMAGE, "图片格式不支持");
        }
        if (image.width() <= 10 || image.height() <= 10) {
            return VisionAnalysisResult.failure(ERROR_INVALID_IMAGE, "图片尺寸过小");
        }

        double ratio = (double) image.width() / image.height();
        if (ratio > MAX_ASPECT_RATIO || ratio < 1.0 / MAX_ASPECT_RATIO) {
            return VisionAnalysisResult.failure(ERROR_INVALID_IMAGE, "图片宽高比异常");
        }

        return VisionAnalysisResult.success("OK");
    }

    private ModelChatRequest buildRequest(String dataUrl, String prompt) {
        return new ModelChatRequest(
                properties.getModel(),
                List.of(new ModelMessage(
                        "user",
                        List.of(
                                ModelMessageContent.image(dataUrl),
                                ModelMessageContent.text(prompt)
                        )
                )),
                List.of("text"),
                true,
                new ModelStreamOptions(true)
        );
    }

    private String truncateReply(String content) {
        if (!StringUtils.hasText(content)) {
            return "";
        }

        int maxReplyCharacters = properties.getMaxReplyCharacters();
        if (maxReplyCharacters <= 0 || content.length() <= maxReplyCharacters) {
            return content;
        }

        if (maxReplyCharacters == 1) {
            return "…";
        }

        return content.substring(0, maxReplyCharacters - 1) + "…";
    }
}
