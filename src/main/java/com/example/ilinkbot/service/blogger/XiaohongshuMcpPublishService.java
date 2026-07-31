package com.example.ilinkbot.service.blogger;

import com.example.ilinkbot.config.XiaohongshuMcpProperties;
import com.example.ilinkbot.model.blogger.XiaohongshuPublishOptions;
import com.example.ilinkbot.model.blogger.XiaohongshuPublishResult;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.DraftResult.DraftMediaItem;
import com.example.ilinkbot.model.content.enums.DraftStatus;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Publishes an approved draft through the local xiaohongshu-mcp process. */
@Slf4j
@Service
@RequiredArgsConstructor
public class XiaohongshuMcpPublishService {

    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s\\]\\}\\\"'<>]+", Pattern.CASE_INSENSITIVE);

    private final XiaohongshuMcpProperties properties;
    private final PublishDraftService publishDraftService;
    private final XiaohongshuMediaPreparationService mediaPreparationService;
    private final XiaohongshuMcpClient mcpClient;
    private final ObjectMapper objectMapper;

    public XiaohongshuPublishResult publish(String ilinkUserId, long draftId, XiaohongshuPublishOptions options) {
        if (!properties.isEnabled()) {
            return XiaohongshuPublishResult.failure(
                    "XHS_MCP_DISABLED", "Enable xiaohongshu.mcp.enabled before publishing");
        }
        DraftResult draft = publishDraftService.getDraft(ilinkUserId, draftId);
        if (!draft.success()) {
            return failure(draft.errorCode(), draft.errorMessage());
        }
        DraftStatus status = DraftStatus.valueOf(draft.status());
        if (status == DraftStatus.PUBLISHED) {
            return new XiaohongshuPublishResult(true, draftId, status.name(), draft.publishedUrl(),
                    "草稿已经发布，无需重复调用", null, null);
        }
        if (status != DraftStatus.APPROVED && status != DraftStatus.PUBLISH_FAILED
                && status != DraftStatus.WAITING_USER_PUBLISH) {
            return failure("XHS_DRAFT_STATUS_INVALID", "draft must be approved before MCP publishing");
        }
        validateDraft(draft);
        List<Path> imagePaths = mediaPreparationService.prepare(draftId, sortedMedia(draft));
        ObjectNode request = buildRequest(draft, imagePaths, options == null ? new XiaohongshuPublishOptions(null, null, null, null) : options);
        String result;
        try {
            log.info("流程=小红书发布 步骤=调用MCP工具 draftId={} tool={} 图片数量={}",
                    draftId, properties.getPublishToolName(), imagePaths.size());
            result = mcpClient.publishContent(properties.getPublishToolName(), request);
        } catch (RuntimeException exception) {
            log.warn("流程=小红书发布 步骤=MCP调用失败 draftId={} 原因={}", draftId, exception.getMessage());
            publishDraftService.markPublishedByMcpFailure(draftId, exception.getMessage());
            String errorCode = exception.getMessage() != null && exception.getMessage().startsWith("XHS_MCP_TIMEOUT")
                    ? "XHS_MCP_TIMEOUT" : "XHS_MCP_CALL_FAILED";
            return failure(errorCode, exception.getMessage());
        }
        if (!isSuccessfulResult(result)) {
            publishDraftService.markPublishedByMcpFailure(draftId, result);
            return new XiaohongshuPublishResult(false, draftId, DraftStatus.PUBLISH_FAILED.name(), null,
                    result, "XHS_MCP_PUBLISH_FAILED", "小红书 MCP 返回失败");
        }
        String publishedUrl = extractUrl(result);
        DraftResult updated = publishDraftService.markPublishedByMcp(draftId, publishedUrl, result);
        log.info("流程=小红书发布 步骤=发布完成 draftId={} urlPresent={}", draftId, StringUtils.hasText(publishedUrl));
        return new XiaohongshuPublishResult(true, draftId, updated.status(), updated.publishedUrl(), result, null, null);
    }

    private ObjectNode buildRequest(DraftResult draft, List<Path> paths, XiaohongshuPublishOptions options) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("title", draft.title());
        node.put("content", draft.body());
        ArrayNode images = node.putArray("images");
        paths.forEach(path -> images.add(path.toAbsolutePath().toString()));
        ArrayNode tags = node.putArray("tags");
        draft.topicTags().forEach(tags::add);
        node.put("visibility", options.visibilityOrDefault());
        node.put("is_original", options.isOriginalOrDefault());
        if (StringUtils.hasText(options.scheduleAt())) node.put("schedule_at", options.scheduleAt());
        ArrayNode products = node.putArray("products");
        options.productsOrEmpty().forEach(products::add);
        return node;
    }

    private List<DraftMediaItem> sortedMedia(DraftResult draft) {
        return draft.mediaItems() == null ? List.of() : draft.mediaItems().stream()
                .filter(item -> item != null && StringUtils.hasText(item.mediaUrl()))
                .sorted(java.util.Comparator.comparingInt(DraftMediaItem::sortOrder))
                .toList();
    }

    private void validateDraft(DraftResult draft) {
        if (!StringUtils.hasText(draft.title()) || draft.title().codePointCount(0, draft.title().length()) > 20) {
            throw new IllegalArgumentException("XHS_TITLE_INVALID");
        }
        if (!StringUtils.hasText(draft.body()) || draft.body().codePointCount(0, draft.body().length()) > 1000) {
            throw new IllegalArgumentException("XHS_CONTENT_INVALID");
        }
        if (sortedMedia(draft).isEmpty()) throw new IllegalArgumentException("PUBLISH_DRAFT_MEDIA_REQUIRED");
    }

    private boolean isSuccessfulResult(String result) {
        if (!StringUtils.hasText(result)) return false;
        String lower = result.toLowerCase();
        return !lower.contains("publish failed") && !lower.contains("error") && !result.contains("发布失败")
                && !result.contains("操作失败");
    }

    private String extractUrl(String result) {
        if (!StringUtils.hasText(result)) return null;
        Matcher matcher = URL_PATTERN.matcher(result);
        return matcher.find() ? matcher.group() : null;
    }

    private XiaohongshuPublishResult failure(String code, String message) {
        return new XiaohongshuPublishResult(false, null, null, null, null, code, message);
    }
}
