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
import com.example.ilinkbot.model.content.dto.DraftRegenerateRequest;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.DraftResult.DraftMediaItem;
import com.example.ilinkbot.model.content.enums.DraftStatus;
import com.example.ilinkbot.service.content.ContentValidationService.ValidationItem;
import com.example.ilinkbot.service.content.ContentValidationService.ValidationResult;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class PublishDraftService {

    private static final String PLATFORM_XIAOHONGSHU = "XIAOHONGSHU";
    private static final String SOURCE_DAILY_CONTENT = "DAILY_CONTENT";

    private final BotUserResolver userResolver;
    private final PublishDraftRepository publishDraftRepository;
    private final PublishMediaRepository publishMediaRepository;
    private final DailyContentPlanRepository dailyContentPlanRepository;
    private final ContentValidationService validationService;

    @Transactional
    public DraftResult createDraft(String ilinkUserId, long dailyContentPlanId, String uniqueKey) {
        if (!StringUtils.hasText(ilinkUserId) || !StringUtils.hasText(uniqueKey)) {
            return DraftResult.failure("INVALID_REQUEST", "ilinkUserId and uniqueKey are required");
        }
        long userId = resolveUserId(ilinkUserId);
        log.info("createDraft userId={} dailyContentPlanId={} uniqueKey={}", userId, dailyContentPlanId, uniqueKey);

        var existing = publishDraftRepository.findByUniqueKey(userId, uniqueKey);
        if (existing.isPresent()) {
            PublishDraftRecord record = existing.get();
            log.info("createDraft idempotent hit userId={} uniqueKey={} draftId={}", userId, uniqueKey, record.id());
            return mapToResult(record, List.of());
        }

        DailyContentPlanRecord daily = dailyContentPlanRepository.findById(dailyContentPlanId)
                .orElseThrow(() -> new ContentException("DAILY_PLAN_NOT_FOUND",
                        "daily content plan not found id=" + dailyContentPlanId));

        PublishDraftRecord draft = publishDraftRepository.insert(userId, dailyContentPlanId,
                daily.contentTitle(), daily.contentBody(), daily.topicTagsJson(),
                daily.coverCopy(), uniqueKey);
        log.info("createDraft created draftId={} userId={}", draft.id(), userId);
        return mapToResult(draft, List.of());
    }

    @Transactional
    public DraftResult validateAndSubmit(long draftId) {
        PublishDraftRecord draft = findDraftOrThrow(draftId);
        log.info("validateAndSubmit draftId={} currentStatus={}", draftId, draft.status());
        ValidationResult transition = validationService.validateDraftStatusTransition(
                DraftStatus.valueOf(draft.status()), DraftStatus.VALIDATING);
        if (!transition.success()) {
            throw new ContentException(transition.errorCode(), transition.errorMessage());
        }
        DraftStatus target = DraftStatus.VALIDATING;
        List<ValidationItem> violations = validationService.validateDraft(draftId);
        boolean hasErrors = violations.stream().anyMatch(v -> !v.warning());
        if (hasErrors) {
            target = DraftStatus.VALIDATION_FAILED;
            publishDraftRepository.updateValidationResult(draftId, target.name(),
                    buildValidationResultJson(violations));
            log.warn("validateAndSubmit failed draftId={} violations={}", draftId, violations.size());
        } else {
            publishDraftRepository.updateStatus(draftId, target.name());
            log.info("validateAndSubmit passed draftId={}", draftId);
        }
        PublishDraftRecord updated = findDraftOrThrow(draftId);
        return mapToResult(updated, violations.stream().map(ValidationItem::message).toList());
    }

    @Transactional
    public DraftResult approve(long draftId, DraftApproveRequest request) {
        PublishDraftRecord draft = findDraftOrThrow(draftId);
        log.info("approve draftId={} currentStatus={} approved={}", draftId, draft.status(), request.approved());

        if (request.approved()) {
            performTransition(draft, DraftStatus.APPROVED);
            publishDraftRepository.updateStatus(draftId, DraftStatus.APPROVED.name());
        } else {
            performTransition(draft, DraftStatus.GENERATING);
            publishDraftRepository.updateValidationResult(draftId, DraftStatus.GENERATING.name(),
                    request.reviewComment() != null ? request.reviewComment() : "rejected by admin");
        }
        PublishDraftRecord updated = findDraftOrThrow(draftId);
        return mapToResult(updated, List.of());
    }

    @Transactional
    public DraftResult editDraft(long draftId, DraftEditRequest request) {
        if (request == null) {
            return DraftResult.failure("INVALID_REQUEST", "edit request body is required");
        }
        PublishDraftRecord draft = findDraftOrThrow(draftId);
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (current == DraftStatus.PUBLISHED || current == DraftStatus.CANCELLED
                || current == DraftStatus.EXPIRED) {
            return DraftResult.failure("INVALID_STATUS", "cannot edit draft in status " + current);
        }
        log.info("editDraft draftId={}", draftId);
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
        PublishDraftRecord updated = findDraftOrThrow(draftId);
        return mapToResult(updated, List.of());
    }

    @Transactional
    public DraftResult regenerateField(long draftId, DraftRegenerateRequest request) {
        if (request == null || request.fields() == null || request.fields().isEmpty()) {
            return DraftResult.failure("INVALID_REQUEST", "at least one field is required for regeneration");
        }
        PublishDraftRecord draft = findDraftOrThrow(draftId);
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (current != DraftStatus.GENERATING && current != DraftStatus.VALIDATION_FAILED
                && current != DraftStatus.FILL_FAILED && current != DraftStatus.PUBLISH_FAILED) {
            return DraftResult.failure("INVALID_STATUS",
                    "can only regenerate in GENERATING/FAILED status, current=" + current);
        }
        log.info("regenerateField draftId={} fields={}", draftId, request.fields());

        publishDraftRepository.updateStatus(draftId, DraftStatus.GENERATING.name());
        PublishDraftRecord updated = findDraftOrThrow(draftId);
        return mapToResult(updated, List.of("field regeneration requested: " + String.join(",", request.fields())));
    }

    @Transactional
    public DraftResult markReadyToFill(long draftId) {
        PublishDraftRecord draft = findDraftOrThrow(draftId);
        performTransition(draft, DraftStatus.READY_TO_FILL);
        publishDraftRepository.updateStatus(draftId, DraftStatus.READY_TO_FILL.name());
        PublishDraftRecord updated = findDraftOrThrow(draftId);
        log.info("markReadyToFill draftId={}", draftId);
        return mapToResult(updated, List.of("media fill ready"));
    }

    @Transactional
    public DraftResult bindMedia(long draftId, List<String> mediaUrls, List<String> imagePrompts) {
        if (mediaUrls == null || mediaUrls.isEmpty()) {
            return DraftResult.failure("INVALID_REQUEST", "at least one media URL is required");
        }
        PublishDraftRecord draft = findDraftOrThrow(draftId);
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (current != DraftStatus.READY_TO_FILL) {
            return DraftResult.failure("INVALID_STATUS",
                    "can only bind media in READY_TO_FILL status, current=" + current);
        }
        log.info("bindMedia draftId={} mediaCount={}", draftId, mediaUrls.size());

        publishMediaRepository.deleteByDraftId(draftId);
        List<PublishMediaRecord> mediaList = new ArrayList<>();
        for (int i = 0; i < mediaUrls.size(); i++) {
            String prompt = (imagePrompts != null && i < imagePrompts.size())
                    ? imagePrompts.get(i) : "";
            PublishMediaRecord media = publishMediaRepository.insert(
                    draftId, mediaUrls.get(i), prompt, "IMAGE", i);
            mediaList.add(media);
        }
        publishDraftRepository.updateStatus(draftId, DraftStatus.WAITING_USER_PUBLISH.name());
        PublishDraftRecord updated = findDraftOrThrow(draftId);
        log.info("bindMedia completed draftId={} boundMedia={}", draftId, mediaList.size());
        return mapToResult(updated, List.of());
    }

    @Transactional(readOnly = true)
    public DraftResult getDraft(long draftId) {
        PublishDraftRecord draft = publishDraftRepository.findById(draftId).orElse(null);
        if (draft == null) {
            return DraftResult.failure("DRAFT_NOT_FOUND", "publish draft not found id=" + draftId);
        }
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
    public DraftResult markPublished(long draftId, String publishedUrl) {
        if (!StringUtils.hasText(publishedUrl)) {
            return DraftResult.failure("INVALID_REQUEST", "publishedUrl is required");
        }
        PublishDraftRecord draft = findDraftOrThrow(draftId);
        performTransition(draft, DraftStatus.PUBLISHED);
        publishDraftRepository.updatePublished(draftId, DraftStatus.PUBLISHED.name(),
                publishedUrl, java.time.OffsetDateTime.now().toString());
        PublishDraftRecord updated = findDraftOrThrow(draftId);
        log.info("markPublished draftId={} url={}", draftId, publishedUrl);
        return mapToResult(updated, List.of());
    }

    @Transactional
    public DraftResult markPublishFailed(long draftId, String reason) {
        PublishDraftRecord draft = findDraftOrThrow(draftId);
        performTransition(draft, DraftStatus.PUBLISH_FAILED);
        publishDraftRepository.updateValidationResult(draftId, DraftStatus.PUBLISH_FAILED.name(),
                StringUtils.hasText(reason) ? reason : "publish failed");
        PublishDraftRecord updated = findDraftOrThrow(draftId);
        log.warn("markPublishFailed draftId={} reason={}", draftId, reason);
        return mapToResult(updated, List.of("publish failed: " + reason));
    }

    @Transactional
    public DraftResult cancelDraft(long draftId) {
        PublishDraftRecord draft = findDraftOrThrow(draftId);
        DraftStatus current = DraftStatus.valueOf(draft.status());
        if (current == DraftStatus.PUBLISHED) {
            return DraftResult.failure("INVALID_STATUS", "cannot cancel a published draft");
        }
        publishDraftRepository.updateStatus(draftId, DraftStatus.CANCELLED.name());
        PublishDraftRecord updated = findDraftOrThrow(draftId);
        log.info("cancelDraft draftId={}", draftId);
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

    private PublishDraftRecord findDraftOrThrow(long draftId) {
        return publishDraftRepository.findById(draftId)
                .orElseThrow(() -> new ContentException("DRAFT_NOT_FOUND",
                        "publish draft not found id=" + draftId));
    }

    private long resolveUserId(String ilinkUserId) {
        try {
            return userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (Exception e) {
            throw new ContentException("USER_CONTEXT_REQUIRED",
                    "user resolution failed: " + e.getMessage());
        }
    }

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
