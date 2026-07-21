package com.example.ilinkbot.handler;

import com.example.ilinkbot.model.image.ImageDownloadResult;
import com.example.ilinkbot.bot.message.InboundMessageContext;
import com.example.ilinkbot.model.image.VisionAnalysisResult;
import com.example.ilinkbot.service.image.ImageMessageService;
import com.example.ilinkbot.service.image.InboundImagePersistenceService;
import com.example.ilinkbot.service.image.VisionService;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
public class ImageMessageHandler {

    private static final String IMAGE_DOWNLOAD_FAILED_REPLY = "这张图片暂时没有下载成功，可以稍后重新发一次呀。";

    private static final String IMAGE_TOO_LARGE_REPLY = "这张图片有点大，可以压缩后再发一次呀。";

    private static final String IMAGE_TOO_LARGE_FOR_VISION_REPLY = "这张图片转换后有点大，暂时无法分析，可以压缩后再发一次呀。";

    private static final String IMAGE_EMPTY_ANALYSIS_REPLY = "我已经看到了图片，但暂时没能得到有效的分析结果，可以重新发一次呀。";

    private static final String IMAGE_ANALYSIS_FAILED_REPLY = "这张图片暂时没有分析成功，可以稍后重新发一次呀。";

    private final ImageMessageService imageMessageService;

    private final VisionService visionService;
    private final InboundImagePersistenceService inboundImagePersistenceService;

    @org.springframework.beans.factory.annotation.Autowired
    public ImageMessageHandler(ImageMessageService imageMessageService, VisionService visionService, InboundImagePersistenceService inboundImagePersistenceService) {
        this.imageMessageService = imageMessageService;
        this.visionService = visionService;
        this.inboundImagePersistenceService = inboundImagePersistenceService;
    }

    public ImageMessageHandler(ImageMessageService imageMessageService, VisionService visionService) {
        this(imageMessageService, visionService, null);
    }

    @Value("${vision.model.prompt}")
    private String imagePrompt;

    public String handle(String userId, MessageItem item) {
        return handle(new InboundMessageContext(userId, null, null, null, null), item);
    }

    public String handle(InboundMessageContext context, MessageItem item) {
        String userId = context.userId();
        log.info("收到图片消息，userId={}", userId);
        ImageDownloadResult result = imageMessageService.downloadAndInspect(userId, item);
        if (!result.success()) {
            return imageDownloadFailureReply(result);
        }

        if (inboundImagePersistenceService != null) {
            inboundImagePersistenceService.persist(context, result.payload());
        }

        VisionAnalysisResult analysisResult = visionService.analyzeImage(result.payload(), imagePrompt);
        if (!analysisResult.success()) {
            return visionFailureReply(analysisResult);
        }

        if (!StringUtils.hasText(analysisResult.content())) {
            return IMAGE_EMPTY_ANALYSIS_REPLY;
        }

        log.info(
                "图片视觉分析成功，userId={}，format={}，size={}，width={}，height={}，replyLength={}",
                userId,
                result.format(),
                result.size(),
                result.width(),
                result.height(),
                analysisResult.content().length()
        );
        return analysisResult.content();
    }

    private String imageDownloadFailureReply(ImageDownloadResult result) {
        if ("图片大小超过限制".equals(result.message())) {
            return IMAGE_TOO_LARGE_REPLY;
        }
        return IMAGE_DOWNLOAD_FAILED_REPLY;
    }

    private String visionFailureReply(VisionAnalysisResult result) {
        if ("IMAGE_TOO_LARGE_FOR_VISION".equals(result.errorCode())) {
            return IMAGE_TOO_LARGE_FOR_VISION_REPLY;
        }
        if ("MODEL_EMPTY_RESPONSE".equals(result.errorCode())) {
            return IMAGE_EMPTY_ANALYSIS_REPLY;
        }
        if ("MODEL_RATE_LIMITED".equals(result.errorCode())) {
            return "图片分析请求有点多，请稍后再试。";
        }
        if ("MODEL_TIMEOUT".equals(result.errorCode())) {
            return "这张图片分析得有点久，刚才没有成功，可以稍后再试一次。";
        }
        return IMAGE_ANALYSIS_FAILED_REPLY;
    }
}
