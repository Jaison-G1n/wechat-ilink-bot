package com.example.ilinkbot.service.content;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.PublishDraftRecord;
import com.example.ilinkbot.db.model.content.PublishMediaRecord;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.db.repository.content.PublishDraftRepository;
import com.example.ilinkbot.db.repository.content.PublishMediaRepository;
import com.example.ilinkbot.exception.ContentException;
import com.example.ilinkbot.model.content.dto.DraftApproveRequest;
import com.example.ilinkbot.model.content.dto.DraftEditRequest;
import com.example.ilinkbot.model.content.dto.DraftMediaBindRequest;
import com.example.ilinkbot.model.content.dto.DraftRegenerateRequest;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.DraftResult.DraftMediaItem;
import com.example.ilinkbot.model.content.enums.DraftStatus;
import com.example.ilinkbot.service.content.ContentValidationService.ValidationItem;
import com.example.ilinkbot.service.content.ContentValidationService.ValidationResult;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class PublishDraftService {

    private static final String PLATFORM_XIAOHONGSHU = "XIAOHONGSHU";
    private static final String SOURCE_DAILY_CONTENT = "DAILY_CONTENT";
    private static final Set<String> REGENERABLE_FIELDS = Set.of(
            "title", "body", "coverCopy", "topicTags");

    private final BotUserResolver userResolver;
    private final PublishDraftRepository publishDraftRepository;
    private final PublishMediaRepository publishMediaRepository;
    private final DailyContentPlanRepository dailyContentPlanRepository;
    private final ContentValidationService validationService;
    // 修复点：新增 AI ChatClient 依赖，用于字段重生成
    @Qualifier("plainChatClient")
    private final ChatClient chatClient;

    @Transactional
    public DraftResult createDraft(String ilinkUserId, long dailyContentPlanId, String uniqueKey) {
        if (!StringUtils.hasText(ilinkUserId) || !StringUtils.hasText(uniqueKey)) {
            return DraftResult.failure("INVALID_REQUEST", "ilinkUserId and uniqueKey are required");
        }
        long userId = resolveUserId(ilinkUserId);
        log.info("createDraft userId={} dailyContentPlanId={} uniqueKey={}", userId, dailyContentPlanId, uniqueKey);

        // 修复点：幂等检查+原子插入+并发冲突回读
        var existingCheck = publishDraftRepository.findByUniqueKey(userId, uniqueKey);
        if (existingCheck.isPresent()) {
            log.info("createDraft idempotent hit userId={} uniqueKey={} draftId={}",
                    userId, uniqueKey, existingCheck.get().id());
            return mapToResult(existingCheck.get(), List.of());
        }

        try {
            DailyContentPlanRecord daily = dailyContentPlanRepository.findByIdAndUserId(dailyContentPlanId, userId)
                    .orElseThrow(() -> new ContentException("DAILY_PLAN_NOT_FOUND",
                            "daily content plan not found id=" + dailyContentPlanId));

            PublishDraftRecord draft = publishDraftRepository.insert(userId, dailyContentPlanId,
                    daily.contentTitle(), daily.contentBody(), daily.topicTagsJson(),
                    daily.coverCopy(), uniqueKey);
            log.info("createDraft created draftId={} userId={}", draft.id(), userId);
            return mapToResult(draft, List.of());
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 修复点：并发唯一键冲突时回读已有记录
            var existingAfterConflict = publishDraftRepository.findByUniqueKey(userId, uniqueKey);
            if (existingAfterConflict.isPresent()) {
                log.info("createDraft idempotent hit after conflict userId={} uniqueKey={} draftId={}",
                        userId, uniqueKey, existingAfterConflict.get().id());
                return mapToResult(existingAfterConflict.get(), List.of());
            }
            throw new ContentException("DUPLICATE_KEY_CONFLICT",
                    "concurrent duplicate key conflict for uniqueKey=" + uniqueKey);
        }
    }

    @Transactional
    public DraftResult validateAndSubmit(String ilinkUserId, long draftId) {
        long userId = resolveUserId(ilinkUserId);
        PublishDraftRecord draft = findOwnedDraftOrThrow(draftId, userId);
        log.info("validateAndSubmit draftId={} currentStatus={} userId={}", draftId, draft.status(), userId);
        ValidationResult transition = validationService.validateDraftStatusTransition(
                DraftStatus.valueOf(draft.status()), DraftStatus.VALIDATING);
        if (!transition.success()) {
            throw new ContentException(transition.errorCode(), transition.errorMessage());
        }
        List<ValidationItem> violations = validationService.validateDraft(draftId);
        boolean hasErrors = violations.stream().anyMatch(v -> !v.warning());
        if (hasErrors) {
            int updated = publishDraftRepository.updateValidationResult(draftId, DraftStatus.VALIDATION_FAILED.name(),
                    buildValidationResultJson(violations));
            if (updated != 1) {
                log.warn("validateAndSubmit status update affected {} rows (expected 1) draftId={}", updated, draftId);
            }
            log.warn("validateAndSubmit failed draftId={} violations={}", draftId, violations.size());
        } else {
            int rows = publishDraftRepository.updateStatusWithPrior(draftId,
                    DraftStatus.WAITING_APPROVAL.name(), DraftStatus.GENERATING.name());
            if (rows != 1) {
                rows = publishDraftRepository.updateStatusWithPrior(draftId,
                        DraftStatus.WAITING_APPROVAL.name(), DraftStatus.VALIDATING.name());
            }
            if (rows != 1) {
                log.warn("validateAndSubmit status transition affected {} rows (expected 1) draftId={}", rows, draftId);
            }
            log.info("validateAndSubmit passed draftId={} -> WAITING_APPROVAL", draftId);
        }
        PublishDraftRecord updated = findOwnedDraftOrThrow(draftId, userId);
        return mapToResult(updated, violations.stream().map(ValidationItem::message).toList());
    }

    // 修复点：新增 submitDraft 方法—校验通过直接到 WAITING_APPROVAL
    @Transactional
    public DraftResult submitDraft(String ilinkUserId, long draftId) {
        return validateAndSubmit(ilinkUserId, draftId);
    }

    @Transactional
    public DraftResult approve(String ilinkUserId, long draftId, DraftApproveRequest request) {
        long userId = resolveUserId(ilinkUserId);
        // 修复点：增加 userId 用户归属校验
        PublishDraftRecord draft = findOwnedDraftOrThrow(draftId, userId);
        log.info("approve draftId={} userId={} currentStatus={} approved={}",
                draftId, userId, draft.status(), request.approved());

        if (request.approved()) {
            performTransition(draft, DraftStatus.APPROVED);
            int rows = publishDraftRepository.updateStatusWithPrior(draftId,
                    DraftStatus.APPROVED.name(), DraftStatus.WAITING_APPROVAL.name());
            if (rows != 1) {
                log.warn("approve status transition affected {} rows (expected 1) draftId={}", rows, draftId);
            }
        } else {
            performTransition(draft, DraftStatus.GENERATING);
            String rejectReason = StringUtils.hasText(request.reviewComment())
                    ? request.reviewComment() : "rejected by admin";
            int rows = publishDraftRepository.updateValidationResult(draftId, DraftStatus.GENERATING.name(), rejectReason);
            if (rows != 1) {
                log.warn("approve reject status update affected {} rows (expected 1) draftId={}", rows, draftId);
            }
        }
        PublishDraftRecord updated = findOwnedDraftOrThrow(draftId, userId);
        return mapToResult(updated, List.of());
    }

    @Transactional
    public DraftResult editDraft(String ilinkUserId, long draftId, DraftEditRequest request) {
        if (request == null) {
            return DraftResult.failure("INVALID_REQUEST", "edit request body is required");
        }
        long userId = resolveUserId(ilinkUserId);
        // 修复点：增加 userId 用户归属校验
        PublishDraftRecord draft = findOwnedDraftOrThrow(draftId, userId);
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (current == DraftStatus.PUBLISHED || current == DraftStatus.CANCELLED
                || current == DraftStatus.EXPIRED) {
            return DraftResult.failure("INVALID_STATUS", "cannot edit draft in status " + current);
        }
        log.info("editDraft draftId={} userId={}", draftId, userId);
        String title = request.title() != null ? request.title() : draft.title();
        String body = request.body() != null ? request.body() : draft.body();
        String tagsJson = request.topicTags() != null
                ? com.alibaba.fastjson2.JSONArray.toJSONString(request.topicTags())
                : draft.topicTagsJson();
        String coverCopy = request.coverCopy() != null ? request.coverCopy() : draft.coverCopy();
        publishDraftRepository.updateContent(draftId, title, body, tagsJson, coverCopy);

        if (request.imageUrls() != null && !request.imageUrls().isEmpty()
                && request.mediaSortOrder() != null && !request.mediaSortOrder().isEmpty()) {
            updateMediaSort(draftId, request.imageUrls(), request.mediaSortOrder());
        }
        PublishDraftRecord updated = findOwnedDraftOrThrow(draftId, userId);
        return mapToResult(updated, List.of());
    }

    @Transactional
    public DraftResult regenerateField(String ilinkUserId, long draftId, DraftRegenerateRequest request) {
        if (request == null || request.fields() == null || request.fields().isEmpty()) {
            return DraftResult.failure("INVALID_REQUEST", "at least one field is required for regeneration");
        }
        long userId = resolveUserId(ilinkUserId);
        // 修复点：增加 userId 用户归属校验
        PublishDraftRecord draft = findOwnedDraftOrThrow(draftId, userId);
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (current != DraftStatus.GENERATING && current != DraftStatus.VALIDATION_FAILED
                && current != DraftStatus.FILL_FAILED && current != DraftStatus.PUBLISH_FAILED) {
            return DraftResult.failure("INVALID_STATUS",
                    "can only regenerate in GENERATING/FAILED status, current=" + current);
        }

        // 修复点：校验重生成字段是否在白名单内
        List<String> invalidFields = request.fields().stream()
                .filter(f -> !REGENERABLE_FIELDS.contains(f))
                .toList();
        if (!invalidFields.isEmpty()) {
            return DraftResult.failure("INVALID_FIELD",
                    "fields not allowed for regeneration: " + String.join(",", invalidFields)
                            + "; allowed: " + String.join(",", REGENERABLE_FIELDS));
        }

        log.info("regenerateField draftId={} userId={} fields={}", draftId, userId, request.fields());

        try {
            // 修复点：调用 AI 实际重生成指定字段
            String context = buildRegenerationContext(draft, request);
            String raw = chatClient.prompt().user(context).call().content();
            if (!StringUtils.hasText(raw)) {
                throw new ContentException("AI_RESPONSE_EMPTY", "AI returned empty response on regeneration");
            }
            var regenerated = parseRegenerationResult(raw, request.fields());

            // 修复点：仅局部更新指定字段
            String title = regenerated.title() != null ? regenerated.title() : draft.title();
            String body = regenerated.body() != null ? regenerated.body() : draft.body();
            String tagsJson = regenerated.topicTags() != null
                    ? com.alibaba.fastjson2.JSONArray.toJSONString(regenerated.topicTags())
                    : draft.topicTagsJson();
            String coverCopy = regenerated.coverCopy() != null ? regenerated.coverCopy() : draft.coverCopy();
            publishDraftRepository.updateContent(draftId, title, body, tagsJson, coverCopy);

            if (regenerated.riskWarnings() != null) {
                publishDraftRepository.updateRiskWarnings(draftId, regenerated.riskWarnings());
            }

            int rows = publishDraftRepository.updateStatusWithPrior(draftId,
                    DraftStatus.GENERATING.name(), String.valueOf(DraftStatus.valueOf(draft.status())));
            if (rows != 1) {
                publishDraftRepository.updateStatus(draftId, DraftStatus.GENERATING.name());
            }
            List<ValidationItem> violations = validationService.validateDraft(draftId);
            boolean hasErrors = violations.stream().anyMatch(v -> !v.warning());
            if (hasErrors) {
                publishDraftRepository.updateValidationResult(draftId, DraftStatus.VALIDATION_FAILED.name(),
                        buildValidationResultJson(violations));
                log.warn("regenerateField validation failed draftId={} violations={}", draftId, violations.size());
            } else {
                rows = publishDraftRepository.updateStatusWithPrior(draftId,
                        DraftStatus.WAITING_APPROVAL.name(), DraftStatus.GENERATING.name());
                if (rows != 1) {
                    log.warn("regenerateField status->WAITING_APPROVAL affected {} rows (expected 1) draftId={}", rows, draftId);
                }
                log.info("regenerateField validation passed draftId={}", draftId);
            }

            PublishDraftRecord updated = findOwnedDraftOrThrow(draftId, userId);
            return mapToResult(updated, violations.stream().map(ValidationItem::message).toList());
        } catch (ContentException e) {
            // 修复点：异常回滚，记录日志
            log.error("regenerateField failed draftId={} fields={} errorCode={} errorMessage={}",
                    draftId, request.fields(), e.getErrorCode(), e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("regenerateField unexpected error draftId={} fields={}", draftId, request.fields(), e);
            throw new ContentException("REGENERATE_FAILED", "field regeneration failed: " + e.getMessage());
        }
    }

    // 修复点：内部方法保留无userId签名供workflow层调用（workflow已完成用户校验）
    @Transactional
    public DraftResult markReadyToFill(long draftId) {
        PublishDraftRecord draft = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND",
                        "publish draft not found id=" + draftId));
        performTransition(draft, DraftStatus.READY_TO_FILL);
        publishDraftRepository.updateStatus(draftId, DraftStatus.READY_TO_FILL.name());
        PublishDraftRecord updated = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND",
                        "publish draft not found id=" + draftId));
        log.info("markReadyToFill draftId={}", draftId);
        return mapToResult(updated, List.of("media fill ready"));
    }

    @Transactional
    public DraftResult bindMedia(long draftId, List<String> mediaUrls, List<String> imagePrompts) {
        if (mediaUrls == null || mediaUrls.isEmpty()) {
            return DraftResult.failure("INVALID_REQUEST", "at least one media URL is required");
        }
        PublishDraftRecord draft = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND",
                        "publish draft not found id=" + draftId));
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (current != DraftStatus.READY_TO_FILL) {
            return DraftResult.failure("INVALID_STATUS",
                    "can only bind media in READY_TO_FILL status, current=" + current);
        }
        log.info("bindMedia draftId={} mediaCount={}", draftId, mediaUrls.size());
        publishMediaRepository.deleteByDraftId(draftId);
        List<PublishMediaRecord> mediaList = new ArrayList<>();
        for (int i = 0; i < mediaUrls.size(); i++) {
            if (!isValidHttpUrl(mediaUrls.get(i))) {
                return DraftResult.failure("INVALID_MEDIA_URL",
                        "invalid media URL: " + mediaUrls.get(i) + "; only http/https URLs are allowed");
            }
            String prompt = (imagePrompts != null && i < imagePrompts.size())
                    ? imagePrompts.get(i) : "";
            PublishMediaRecord media = publishMediaRepository.insert(
                    draftId, mediaUrls.get(i), prompt, "IMAGE", i);
            mediaList.add(media);
        }
        publishDraftRepository.updateStatusWithPrior(draftId,
                DraftStatus.WAITING_USER_PUBLISH.name(), DraftStatus.READY_TO_FILL.name());
        PublishDraftRecord updated = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND",
                        "publish draft not found id=" + draftId));
        log.info("bindMedia completed draftId={} boundMedia={}", draftId, mediaList.size());
        return mapToResult(updated, List.of());
    }

    @Transactional
    public DraftResult bindMediaWithUserAuth(String ilinkUserId, long draftId,
            List<String> mediaUrls, List<String> imagePrompts) {
        long userId = resolveUserId(ilinkUserId);
        PublishDraftRecord draft = findOwnedDraftOrThrow(draftId, userId);
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (current == DraftStatus.PUBLISHED || current == DraftStatus.CANCELLED
                || current == DraftStatus.EXPIRED) {
            return DraftResult.failure("INVALID_STATUS",
                    "cannot modify media in status " + current);
        }
        if (mediaUrls == null || mediaUrls.isEmpty()) {
            return DraftResult.failure("INVALID_REQUEST", "at least one media URL is required");
        }
        log.info("bindMediaWithUserAuth draftId={} userId={} mediaCount={}", draftId, userId, mediaUrls.size());
        for (String url : mediaUrls) {
            if (!isValidHttpUrl(url)) {
                return DraftResult.failure("INVALID_MEDIA_URL",
                        "invalid media URL: " + url + "; only http/https URLs are allowed");
            }
        }
        publishMediaRepository.deleteByDraftId(draftId);
        for (int i = 0; i < mediaUrls.size(); i++) {
            String prompt = (imagePrompts != null && i < imagePrompts.size())
                    ? imagePrompts.get(i) : "";
            publishMediaRepository.insert(draftId, mediaUrls.get(i), prompt, "IMAGE", i);
        }
        PublishDraftRecord updated = findOwnedDraftOrThrow(draftId, userId);
        log.info("bindMediaWithUserAuth completed draftId={}", draftId);
        return mapToResult(updated, List.of());
    }

    private boolean isValidHttpUrl(String url) {
        return url != null && (url.startsWith("http://") || url.startsWith("https://"));
    }

    // 修复点：内部方法保留无userId签名供workflow层调用
    @Transactional
    public DraftResult markPublished(long draftId, String publishedUrl) {
        if (!StringUtils.hasText(publishedUrl)) {
            return DraftResult.failure("INVALID_REQUEST", "publishedUrl is required");
        }
        PublishDraftRecord draft = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND",
                        "publish draft not found id=" + draftId));
        performTransition(draft, DraftStatus.PUBLISHED);
        publishDraftRepository.updatePublished(draftId, DraftStatus.PUBLISHED.name(),
                publishedUrl, java.time.OffsetDateTime.now().toString());
        PublishDraftRecord updated = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND",
                        "publish draft not found id=" + draftId));
        log.info("markPublished draftId={} url={}", draftId, publishedUrl);
        return mapToResult(updated, List.of());
    }

    // 修复点：内部方法保留无userId签名供workflow层调用
    @Transactional
    public DraftResult markPublishFailed(long draftId, String reason) {
        PublishDraftRecord draft = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND",
                        "publish draft not found id=" + draftId));
        performTransition(draft, DraftStatus.PUBLISH_FAILED);
        publishDraftRepository.updateValidationResult(draftId, DraftStatus.PUBLISH_FAILED.name(),
                StringUtils.hasText(reason) ? reason : "publish failed");
        PublishDraftRecord updated = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND",
                        "publish draft not found id=" + draftId));
        log.warn("markPublishFailed draftId={} reason={}", draftId, reason);
        return mapToResult(updated, List.of("publish failed: " + reason));
    }

    /**
     * 将生图服务返回的图片地址写入草稿媒体表。
     *
     * <p>该操作只替换媒体，不改变草稿审核状态；这样图片可以在审核前或审核后绑定，
     * 但 MCP 发布仍然只允许 APPROVED、WAITING_USER_PUBLISH 或重试状态。</p>
     */
    @Transactional
    public DraftResult bindDraftMedia(String ilinkUserId, long draftId, DraftMediaBindRequest request) {
        if (request == null || request.mediaUrls() == null || request.mediaUrls().isEmpty()) {
            return DraftResult.failure("MEDIA_REQUIRED", "at least one media URL is required");
        }
        long userId = resolveUserId(ilinkUserId);
        PublishDraftRecord draft = findOwnedDraftOrThrow(draftId, userId);
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (validationService.isTerminalStatus(current)) {
            return DraftResult.failure("DRAFT_TERMINAL", "cannot bind media to " + current + " draft");
        }

        List<String> prompts = request.imagePrompts() == null ? List.of() : request.imagePrompts();
        publishMediaRepository.deleteByDraftId(draftId);
        for (int index = 0; index < request.mediaUrls().size(); index++) {
            String prompt = index < prompts.size() && prompts.get(index) != null
                    ? prompts.get(index) : "";
            publishMediaRepository.insert(draftId, request.mediaUrls().get(index), prompt, "IMAGE", index);
        }
        log.info("bindDraftMedia completed draftId={} userId={} mediaCount={} status={}",
                draftId, userId, request.mediaUrls().size(), current);
        return mapToResult(
                publishDraftRepository.findById(draftId)
                        .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND",
                                "publish draft not found id=" + draftId)),
                List.of());
    }

    /** MCP 已经完成外部发布后，允许 APPROVED 草稿直接进入 PUBLISHED。 */
    /** 记录自动生图失败原因，保留 GENERATING 状态以便用户修复配置后重试。 */
    @Transactional
    public DraftResult recordMediaGenerationFailure(String ilinkUserId, long draftId, String reason) {
        long userId = resolveUserId(ilinkUserId);
        PublishDraftRecord draft = findOwnedDraftOrThrow(draftId, userId);
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (validationService.isTerminalStatus(current)) {
            return mapToResult(draft, List.of());
        }
        publishDraftRepository.updateValidationResult(
                draftId, current.name(), StringUtils.hasText(reason) ? reason : "image generation failed");
        PublishDraftRecord updated = findOwnedDraftOrThrow(draftId, userId);
        log.warn("recordMediaGenerationFailure draftId={} userId={} status={}", draftId, userId, current);
        return mapToResult(updated, List.of("image generation failed"));
    }

    @Transactional
    public DraftResult markPublishedByMcp(long draftId, String publishedUrl, String mcpResult) {
        PublishDraftRecord draft = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND", "publish draft not found id=" + draftId));
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (current == DraftStatus.PUBLISHED) {
            return mapToResult(draft, List.of());
        }
        if (current != DraftStatus.APPROVED && current != DraftStatus.PUBLISH_FAILED
                && current != DraftStatus.WAITING_USER_PUBLISH) {
            throw new ContentException("INVALID_STATUS_TRANSITION",
                    "cannot mark MCP published from " + current);
        }
        // MCP 当前版本不一定返回帖子 URL，保存可审计的返回文本，同时允许 published_url 为空。
        publishDraftRepository.updatePublished(draftId, DraftStatus.PUBLISHED.name(),
                StringUtils.hasText(publishedUrl) ? publishedUrl : null,
                java.time.OffsetDateTime.now().toString());
        if (StringUtils.hasText(mcpResult)) {
            publishDraftRepository.updateValidationResult(draftId, DraftStatus.PUBLISHED.name(), mcpResult);
        }
        PublishDraftRecord updated = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND", "publish draft not found id=" + draftId));
        log.info("markPublishedByMcp draftId={} urlPresent={}", draftId, StringUtils.hasText(publishedUrl));
        return mapToResult(updated, List.of());
    }

    /** MCP 调用失败时记录失败状态，允许用户后续重新审核或重试。 */
    @Transactional
    public DraftResult markPublishedByMcpFailure(long draftId, String reason) {
        PublishDraftRecord draft = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND", "publish draft not found id=" + draftId));
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (current == DraftStatus.PUBLISHED) {
            return mapToResult(draft, List.of());
        }
        if (current != DraftStatus.APPROVED && current != DraftStatus.PUBLISH_FAILED
                && current != DraftStatus.WAITING_USER_PUBLISH) {
            throw new ContentException("INVALID_STATUS_TRANSITION",
                    "cannot mark MCP publish failed from " + current);
        }
        publishDraftRepository.updateValidationResult(draftId, DraftStatus.PUBLISH_FAILED.name(),
                StringUtils.hasText(reason) ? reason : "MCP publish failed");
        PublishDraftRecord updated = publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND", "publish draft not found id=" + draftId));
        log.warn("markPublishedByMcpFailure draftId={}", draftId);
        return mapToResult(updated, List.of("MCP publish failed"));
    }

    @Transactional(readOnly = true)
    public DraftResult getDraft(String ilinkUserId, long draftId) {
        long userId = resolveUserId(ilinkUserId);
        PublishDraftRecord draft = findOwnedDraftOrThrow(draftId, userId);
        return mapToResult(draft, List.of());
    }

    @Transactional(readOnly = true)
    public List<DraftResult> listDrafts(String ilinkUserId, String statusFilter) {
        if (!StringUtils.hasText(ilinkUserId)) {
            return List.of();
        }
        long userId = resolveUserId(ilinkUserId);
        List<PublishDraftRecord> drafts = StringUtils.hasText(statusFilter)
                ? publishDraftRepository.findByStatus(userId, statusFilter)
                : publishDraftRepository.findByUserId(userId);
        return drafts.stream().map(d -> mapToResult(d, List.of())).toList();
    }

    @Transactional
    public DraftResult cancelDraft(String ilinkUserId, long draftId) {
        long userId = resolveUserId(ilinkUserId);
        PublishDraftRecord draft = findOwnedDraftOrThrow(draftId, userId);
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (current == DraftStatus.PUBLISHED) {
            return DraftResult.failure("INVALID_STATUS", "cannot cancel a published draft");
        }
        publishDraftRepository.updateStatus(draftId, DraftStatus.CANCELLED.name());
        PublishDraftRecord updated = findOwnedDraftOrThrow(draftId, userId);
        log.info("cancelDraft draftId={} userId={}", draftId, userId);
        return mapToResult(updated, List.of("draft cancelled"));
    }

    private void performTransition(PublishDraftRecord draft, DraftStatus target) {
        DraftStatus current = DraftStatus.valueOf(draft.status());
        ValidationResult result = validationService.validateDraftStatusTransition(current, target);
        if (!result.success()) {
            throw new ContentException(result.errorCode(), result.errorMessage());
        }
    }

    private void updateMediaSort(long draftId, List<String> imageUrls, List<Integer> sortOrder) {
        List<PublishMediaRecord> existing = publishMediaRepository.findByDraftId(draftId);
        for (PublishMediaRecord media : existing) {
            int idx = imageUrls.indexOf(media.mediaUrl());
            if (idx >= 0 && idx < sortOrder.size()) {
                publishMediaRepository.updateSortOrder(media.id(), sortOrder.get(idx));
            }
        }
    }

    // 修复点：新增用户归属校验，禁止单ID查询数据
    private PublishDraftRecord findOwnedDraftOrThrow(long draftId, long userId) {
        return publishDraftRepository.findByIdAndUserId(draftId, userId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND_OR_FORBIDDEN",
                        "publish draft not found or access denied id=" + draftId));
    }

    private long resolveUserId(String ilinkUserId) {
        try {
            return userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (Exception e) {
            throw new ContentException("USER_CONTEXT_REQUIRED",
                    "user resolution failed: " + e.getMessage());
        }
    }

    // 修复点：AI重生成上下文构建
    private String buildRegenerationContext(PublishDraftRecord draft, DraftRegenerateRequest request) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是一位小红书美食健身博主的内容助手。请根据下面草稿内容，重新生成指定字段。\n\n");
        sb.append("当前草稿内容：\n");
        sb.append("标题：").append(draft.title()).append("\n");
        sb.append("正文：").append(draft.body()).append("\n");
        sb.append("封面文案：").append(draft.coverCopy()).append("\n");
        sb.append("话题标签：").append(draft.topicTagsJson()).append("\n");
        sb.append("风险提示：").append(draft.riskWarnings()).append("\n\n");
        sb.append("需要重新生成的字段：").append(String.join(",", request.fields())).append("\n");
        if (StringUtils.hasText(request.additionalHint())) {
            sb.append("额外要求：").append(request.additionalHint()).append("\n");
        }
        sb.append("""
                请严格按照以下JSON格式输出，只包含请求重生成的字段：
                {
                  "title": "新标题",
                  "body": "新正文",
                  "coverCopy": "新封面文案",
                  "topicTags": ["标签1", "标签2"],
                  "riskWarnings": "风险提示或'无'"
                }
                不需要重生成的字段请设为null。
                """);
        return sb.toString();
    }

    private RegenerationResult parseRegenerationResult(String raw, List<String> requestedFields) {
        String json = raw.trim();
        if (json.startsWith("```")) {
            int start = json.indexOf('\n');
            int end = json.lastIndexOf("```");
            json = (start > 0 && end > start) ? json.substring(start, end).trim() : json;
        }
        com.alibaba.fastjson2.JSONObject obj;
        try {
            obj = com.alibaba.fastjson2.JSONObject.parseObject(json);
        } catch (Exception e) {
            log.warn("regenerateField AI response parse failed, raw={}", raw);
            throw new ContentException("AI_RESPONSE_PARSE_FAILED",
                    "failed to parse AI regeneration response as JSON: " + e.getMessage());
        }
        String title = requestedFields.contains("title") ? obj.getString("title") : null;
        String body = requestedFields.contains("body") ? obj.getString("body") : null;
        List<String> topicTags = requestedFields.contains("topicTags")
                ? (obj.getJSONArray("topicTags") == null ? null : obj.getJSONArray("topicTags").toList(String.class))
                : null;
        String coverCopy = requestedFields.contains("coverCopy") ? obj.getString("coverCopy") : null;
        String riskWarnings = requestedFields.contains("riskWarnings") ? obj.getString("riskWarnings") : null;
        return new RegenerationResult(title, body, topicTags, coverCopy, riskWarnings);
    }

    private record RegenerationResult(String title, String body, List<String> topicTags, String coverCopy, String riskWarnings) {}

    private DraftResult mapToResult(PublishDraftRecord record, List<String> warnings) {
        List<PublishMediaRecord> mediaRecords = publishMediaRepository.findByDraftId(record.id());
        List<DraftMediaItem> mediaItems = mediaRecords.stream()
                .map(m -> new DraftMediaItem(m.id(), m.mediaUrl(), m.imagePrompt(),
                        m.mediaType(), m.sortOrder()))
                .toList();
        List<String> tags = parseJsonArray(record.topicTagsJson());
        return DraftResult.success(record.id(), record.dailyContentPlanId(),
                record.title(), record.body(), tags, record.coverCopy(),
                record.status(), record.platformType(), record.riskWarnings(),
                record.validationResult(), record.publishedUrl(),
                record.publishedAt() != null ? record.publishedAt().toString() : null,
                mediaItems, record.createdAt().toString(), record.updatedAt().toString());
    }

    private List<String> parseJsonArray(String json) {
        if (!StringUtils.hasText(json) || "[]".equals(json)) return List.of();
        try {
            return com.alibaba.fastjson2.JSON.parseArray(json, String.class);
        } catch (Exception e) {
            return List.of();
        }
    }

    private String buildValidationResultJson(List<ValidationItem> violations) {
        return com.alibaba.fastjson2.JSONArray.from(violations.stream()
                .map(v -> {
                    com.alibaba.fastjson2.JSONObject obj = new com.alibaba.fastjson2.JSONObject();
                    obj.put("code", v.code());
                    obj.put("message", v.message());
                    obj.put("warning", v.warning());
                    return obj;
                }).toList()).toJSONString();
    }
}
