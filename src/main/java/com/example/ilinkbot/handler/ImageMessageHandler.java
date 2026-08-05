package com.example.ilinkbot.handler;

import com.example.ilinkbot.bot.message.InboundMessageContext;
import com.example.ilinkbot.model.image.ImageDownloadResult;
import com.example.ilinkbot.model.image.ImagePayload;
import com.example.ilinkbot.model.image.VisionAnalysisResult;
import com.example.ilinkbot.service.conversation.FollowUpConversationService;
import com.example.ilinkbot.service.image.ImageMessageService;
import com.example.ilinkbot.service.image.InboundImagePersistenceService;
import com.example.ilinkbot.service.image.VisionService;
import com.example.ilinkbot.storage.MediaStorageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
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

    private static final String DISCOVERY_PROMPT = """
            用户只发送了一张图片，还没有说明具体需求。请先理解图片，再推测用户最可能需要的后续帮助。
            只输出一个 JSON 对象，不要输出 Markdown、代码块或其他文字，格式如下：
            {"summary":"不超过80字的客观概括","suggestions":[{"action":"动作枚举"}]}

            suggestions 最多两个，只能从以下动作中选择：
            EXTRACT_TEXT：提取和整理图片文字
            TRANSLATE_TEXT：识别并翻译图片中的外文
            DIAGNOSE_ERROR：分析报错截图并给修改步骤
            SUMMARIZE_DOCUMENT：总结通知、文档或表格
            INTERPRET_CHART：解读图表趋势和异常
            WRITE_CAPTION：为照片写简短配文
            DESCRIBE_DETAILS：详细描述画面
            IDENTIFY_OBJECT：识别主要物品或场景

            只描述能够确认的内容，不猜测身份、隐私和敏感属性。没有合理建议时 suggestions 返回空数组。
            """;

    private final ImageMessageService imageMessageService;
    private final VisionService visionService;
    private final InboundImagePersistenceService inboundImagePersistenceService;
    private final FollowUpConversationService followUpConversationService;
    private final MediaStorageService mediaStorageService;
    private final ObjectMapper objectMapper;

    @Value("${vision.model.prompt}")
    private String imagePrompt;

    @Autowired
    public ImageMessageHandler(
            ImageMessageService imageMessageService,
            VisionService visionService,
            InboundImagePersistenceService inboundImagePersistenceService,
            FollowUpConversationService followUpConversationService,
            MediaStorageService mediaStorageService,
            ObjectMapper objectMapper
    ) {
        this.imageMessageService = imageMessageService;
        this.visionService = visionService;
        this.inboundImagePersistenceService = inboundImagePersistenceService;
        this.followUpConversationService = followUpConversationService;
        this.mediaStorageService = mediaStorageService;
        this.objectMapper = objectMapper;
    }

    public ImageMessageHandler(
            ImageMessageService imageMessageService,
            VisionService visionService,
            InboundImagePersistenceService inboundImagePersistenceService
    ) {
        this(imageMessageService, visionService, inboundImagePersistenceService, null, null, new ObjectMapper());
    }

    public ImageMessageHandler(ImageMessageService imageMessageService, VisionService visionService) {
        this(imageMessageService, visionService, null);
    }

    public String handle(String userId, MessageItem item) {
        return handle(new InboundMessageContext(userId, null, null, null, null), item, null);
    }

    public String handle(InboundMessageContext context, MessageItem item) {
        return handle(context, item, null);
    }

    public String handle(InboundMessageContext context, MessageItem item, String explicitInstruction) {
        String userId = context.userId();
        log.info("收到图片消息，userId={}", userId);
        ImageDownloadResult result = imageMessageService.downloadAndInspect(userId, item);
        if (!result.success()) {
            return imageDownloadFailureReply(result);
        }

        Optional<String> relativeStoragePath = inboundImagePersistenceService == null
                ? Optional.empty()
                : inboundImagePersistenceService.persist(context, result.payload());
        VisionAnalysisResult analysisResult = analyze(
                userId,
                result.payload(),
                explicitInstruction,
                relativeStoragePath.orElse(null)
        );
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

    private VisionAnalysisResult analyze(
            String userId,
            ImagePayload payload,
            String explicitInstruction,
            String relativeStoragePath
    ) {
        if (StringUtils.hasText(explicitInstruction)) {
            log.info("Image direct instruction selected user={} instructionLength={}", mask(userId), explicitInstruction.length());
            return visionService.analyzeImage(payload, directInstructionPrompt(explicitInstruction));
        }
        if (followUpConversationService == null || objectMapper == null) {
            return visionService.analyzeImage(payload, imagePrompt);
        }

        VisionAnalysisResult discoveryResult = visionService.analyzeImage(payload, DISCOVERY_PROMPT);
        if (!discoveryResult.success() || !StringUtils.hasText(discoveryResult.content())) {
            return discoveryResult;
        }

        Optional<ImageDiscovery> discovery = parseDiscovery(discoveryResult.content());
        if (discovery.isEmpty()) {
            log.warn("Image follow-up discovery response was not structured user={}", mask(userId));
            return visionService.analyzeImage(payload, imagePrompt);
        }

        ImageDiscovery value = discovery.get();
        if (value.suggestions().isEmpty() || !StringUtils.hasText(relativeStoragePath) || mediaStorageService == null) {
            return VisionAnalysisResult.success(value.summary());
        }

        StoredImageReference reference = new StoredImageReference(
                relativeStoragePath,
                payload.format(),
                payload.mimeType(),
                payload.width(),
                payload.height(),
                payload.size()
        );
        List<FollowUpConversationService.Option<StoredImageReference>> options = value.suggestions().stream()
                .map(suggestion -> new FollowUpConversationService.Option<StoredImageReference>(
                        suggestion.type().name(),
                        suggestion.label(),
                        (ignoredUserId, storedImage) -> executeStoredImage(storedImage, suggestion.type())
                ))
                .toList();
        return VisionAnalysisResult.success(followUpConversationService.register(
                userId,
                "IMAGE_DISCOVERY",
                reference,
                value.summary(),
                options
        ));
    }

    private String executeStoredImage(StoredImageReference reference, ActionType actionType) {
        Optional<ImagePayload> image = loadStoredImage(reference);
        if (image.isEmpty()) {
            return "上一张图片已经无法读取了，可以重新发一次图片呀。";
        }

        VisionAnalysisResult result = visionService.analyzeImage(image.get(), actionPrompt(actionType));
        if (!result.success()) {
            return visionFailureReply(result);
        }
        return StringUtils.hasText(result.content()) ? result.content() : IMAGE_EMPTY_ANALYSIS_REPLY;
    }

    /** 供 follow-up 跨实例执行使用：反序列化持久化 payload 后复用同一套视觉分析逻辑。 */
    public String executeStoredImageFollowUp(String userId, String actionName, String payloadJson) {
        try {
            StoredImageReference reference = objectMapper.readValue(payloadJson, StoredImageReference.class);
            return executeStoredImage(reference, ActionType.valueOf(actionName));
        } catch (Exception exception) {
            log.debug("Stored image follow-up payload invalid", exception);
            return "上一张图片已经无法读取了，可以重新发一次图片呀。";
        }
    }

    private Optional<ImagePayload> loadStoredImage(StoredImageReference reference) {
        try {
            Path path = mediaStorageService.resolve(reference.relativeStoragePath());
            if (!Files.isRegularFile(path)) {
                return Optional.empty();
            }
            byte[] bytes = Files.readAllBytes(path);
            if (bytes.length == 0 || bytes.length != reference.size()) {
                return Optional.empty();
            }
            return Optional.of(new ImagePayload(
                    bytes,
                    reference.format(),
                    reference.mimeType(),
                    reference.width(),
                    reference.height(),
                    bytes.length
            ));
        } catch (IOException | RuntimeException exception) {
            log.debug("Stored image follow-up read failed", exception);
            return Optional.empty();
        }
    }

    private Optional<ImageDiscovery> parseDiscovery(String content) {
        try {
            JsonNode root = objectMapper.readTree(extractJson(content));
            String summary = limitedText(root.path("summary").asText(), 200);
            if (!StringUtils.hasText(summary)) {
                return Optional.empty();
            }

            List<SuggestedAction> suggestions = new ArrayList<>();
            JsonNode nodes = root.path("suggestions");
            if (nodes.isArray()) {
                for (JsonNode node : nodes) {
                    parseAction(node).ifPresent(action -> {
                        if (suggestions.size() < 2 && suggestions.stream().noneMatch(existing -> existing.type() == action.type())) {
                            suggestions.add(action);
                        }
                    });
                }
            }
            return Optional.of(new ImageDiscovery(summary, List.copyOf(suggestions)));
        } catch (IOException | RuntimeException exception) {
            return Optional.empty();
        }
    }

    private Optional<SuggestedAction> parseAction(JsonNode node) {
        try {
            ActionType type = ActionType.valueOf(node.path("action").asText().trim().toUpperCase(Locale.ROOT));
            return Optional.of(new SuggestedAction(type));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    private String extractJson(String content) {
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("image discovery JSON is missing");
        }
        return content.substring(start, end + 1);
    }

    private String directInstructionPrompt(String instruction) {
        return """
                请根据图片完成用户的明确要求。只处理能够确认的信息，不得编造看不清的内容。
                用户要求：%s
                使用中文直接给出结果；如果信息不足，请明确说明。
                """.formatted(instruction.trim());
    }

    private String actionPrompt(ActionType actionType) {
        return switch (actionType) {
            case EXTRACT_TEXT -> "请准确提取图片中的可见文字，保持原有顺序，并整理成易读格式。看不清的部分标记为[无法辨认]。";
            case TRANSLATE_TEXT -> "请识别图片中的外文并翻译成中文，同时保留重要原文；无法确认的内容不要猜测。";
            case DIAGNOSE_ERROR -> "请分析报错截图，先指出核心错误和最可能原因，再给出按顺序可执行的修改步骤。不要编造截图中不存在的信息。";
            case SUMMARIZE_DOCUMENT -> "请阅读图片中的通知、文档或表格，提取主题、时间、地点、要求和关键结论，并整理成简洁要点。";
            case INTERPRET_CHART -> "请解读图片中的图表，说明指标、主要趋势、明显异常和能够从图中支持的结论。";
            case WRITE_CAPTION -> "请根据图片内容写三条自然、简短、风格不同的中文配文，不要虚构人物身份和地点。";
            case DESCRIBE_DETAILS -> "请详细描述图片画面，包括主体、环境、文字、布局和明显细节；不确定的内容要明确说明。";
            case IDENTIFY_OBJECT -> "请识别图片中的主要物品或场景，说明判断依据；无法准确识别时给出可能类别并标注不确定性。";
        };
    }

    private String limitedText(String text, int maxLength) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        String value = text.trim();
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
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

    private String mask(String userId) {
        return userId == null ? "unknown" : Integer.toHexString(userId.hashCode());
    }

    private enum ActionType {
        EXTRACT_TEXT,
        TRANSLATE_TEXT,
        DIAGNOSE_ERROR,
        SUMMARIZE_DOCUMENT,
        INTERPRET_CHART,
        WRITE_CAPTION,
        DESCRIBE_DETAILS,
        IDENTIFY_OBJECT
    }

    private record SuggestedAction(ActionType type) {

        private String label() {
            return switch (type) {
                case EXTRACT_TEXT -> "提取图片中的文字并整理";
                case TRANSLATE_TEXT -> "识别并翻译图片中的外文";
                case DIAGNOSE_ERROR -> "定位原因并给出修改步骤";
                case SUMMARIZE_DOCUMENT -> "提取关键信息并整理成要点";
                case INTERPRET_CHART -> "解读图表趋势和异常";
                case WRITE_CAPTION -> "写一段朋友圈配文";
                case DESCRIBE_DETAILS -> "详细描述画面";
                case IDENTIFY_OBJECT -> "识别主要物品或场景";
            };
        }
    }

    private record ImageDiscovery(String summary, List<SuggestedAction> suggestions) {
    }

    private record StoredImageReference(
            String relativeStoragePath,
            String format,
            String mimeType,
            int width,
            int height,
            long size
    ) {
    }
}
