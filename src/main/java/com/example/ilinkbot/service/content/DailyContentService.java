package com.example.ilinkbot.service.content;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.db.repository.content.PublishDraftRepository;
import com.example.ilinkbot.db.repository.content.PublishMediaRepository;
import com.example.ilinkbot.db.repository.content.WeeklyPlanRepository;
import com.example.ilinkbot.exception.ContentException;
import com.example.ilinkbot.model.content.dto.DailyContentResult;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.GenerateContentRequest;
import com.example.ilinkbot.service.content.ContentGenerationService.AiParsedContent;
import com.example.ilinkbot.service.content.ContentGenerationService.GenerationResult;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class DailyContentService {

    private final BotUserResolver userResolver;
    private final WeeklyPlanRepository weeklyPlanRepository;
    private final DailyContentPlanRepository dailyContentPlanRepository;
    private final PublishDraftRepository publishDraftRepository;
    private final PublishMediaRepository publishMediaRepository;
    private final ContentGenerationService contentGenerationService;
    private final DraftMediaGenerationService draftMediaGenerationService;

    @Autowired
    public DailyContentService(BotUserResolver userResolver,
            WeeklyPlanRepository weeklyPlanRepository,
            DailyContentPlanRepository dailyContentPlanRepository,
            PublishDraftRepository publishDraftRepository,
            PublishMediaRepository publishMediaRepository,
            ContentGenerationService contentGenerationService,
            DraftMediaGenerationService draftMediaGenerationService) {
        this.userResolver = userResolver;
        this.weeklyPlanRepository = weeklyPlanRepository;
        this.dailyContentPlanRepository = dailyContentPlanRepository;
        this.publishDraftRepository = publishDraftRepository;
        this.publishMediaRepository = publishMediaRepository;
        this.contentGenerationService = contentGenerationService;
        this.draftMediaGenerationService = draftMediaGenerationService;
    }

    /** 兼容不需要自动生图的单元测试和旧调用方。 */
    public DailyContentService(BotUserResolver userResolver,
            WeeklyPlanRepository weeklyPlanRepository,
            DailyContentPlanRepository dailyContentPlanRepository,
            PublishDraftRepository publishDraftRepository,
            ContentGenerationService contentGenerationService) {
        this(userResolver, weeklyPlanRepository, dailyContentPlanRepository,
                publishDraftRepository, null, contentGenerationService, null);
    }

    @Transactional
    public DailyContentResult generateDailyContent(GenerateContentRequest request) {
        if (request == null || !StringUtils.hasText(request.ilinkUserId())
                || !StringUtils.hasText(request.planDate())
                || !StringUtils.hasText(request.uniqueKey())) {
            log.warn("generateDailyContent failed: missing required fields");
            return DailyContentResult.failure("INVALID_REQUEST",
                    "ilinkUserId/planDate/uniqueKey are required");
        }
        long userId = resolveUserId(request.ilinkUserId());
        log.info("generateDailyContent userId={} weeklyPlanId={} planDate={} uniqueKey={}",
                userId, request.weeklyPlanId(), request.planDate(), request.uniqueKey());

        var existing = dailyContentPlanRepository.findByUniqueKeyAndUserId(
                request.weeklyPlanId(), request.uniqueKey(), userId);
        if (existing.isPresent()) {
            DailyContentPlanRecord record = existing.get();
            log.info("generateDailyContent idempotent hit userId={} uniqueKey={} planId={}",
                    userId, request.uniqueKey(), record.id());
            return mapToResult(record, List.of());
        }

        try {
            WeeklyPlanRecord weekly = weeklyPlanRepository.findByIdAndUserId(request.weeklyPlanId(), userId)
                    .orElseThrow(() -> new ContentException("WEEKLY_PLAN_NOT_FOUND_OR_FORBIDDEN",
                            "weekly plan not found or access denied id=" + request.weeklyPlanId()));

            DailyContentPlanRecord daily = dailyContentPlanRepository.insert(
                    request.weeklyPlanId(), request.planDate(), request.uniqueKey());

            GenerationResult genResult = contentGenerationService.generateFullContent(
                    weekly, daily, request.planDate(),
                    request.category() != null ? request.category().getDescription() : null);
            AiParsedContent ai = genResult.content();

            boolean nutritionComplete = StringUtils.hasText(genResult.nutritionDataJson())
                    && !"{}".equals(genResult.nutritionDataJson());
            String finalStatus;
            if (genResult.fieldsComplete() && nutritionComplete) {
                finalStatus = "GENERATED";
            } else {
                finalStatus = "DRAFT";
                log.warn("generateDailyContent fields/nutrition incomplete userId={} planId={} missing={} nutritionComplete={}",
                        userId, daily.id(), genResult.missingFields(), nutritionComplete);
            }

            dailyContentPlanRepository.updateContent(daily.id(), ai.title(), ai.body(),
                    com.alibaba.fastjson2.JSONArray.toJSONString(ai.topicTags()),
                    ai.coverCopy(),
                    com.alibaba.fastjson2.JSONArray.toJSONString(ai.imagePrompts()),
                    "[]",
                    com.alibaba.fastjson2.JSONArray.toJSONString(ai.dishSteps()),
                    genResult.nutritionDataJson(),
                    ai.workoutContent(),
                    ai.videoScript(),
                    ai.voiceScript(),
                    com.alibaba.fastjson2.JSONArray.toJSONString(ai.storyboard()),
                    ai.riskWarnings(),
                    ai.suggestedPublishTime(),
                    finalStatus,
                    genResult.ingredientsJson());

            DailyContentPlanRecord updated = dailyContentPlanRepository.findById(daily.id())
                    .orElse(daily);
            log.info("generateDailyContent completed userId={} planId={} status={}", userId, updated.id(), finalStatus);
            return mapToResult(updated, ai.warnings());
        } catch (DuplicateKeyException e) {
            var existingAfterConflict = dailyContentPlanRepository.findByUniqueKeyAndUserId(
                    request.weeklyPlanId(), request.uniqueKey(), userId);
            if (existingAfterConflict.isPresent()) {
                log.info("generateDailyContent idempotent hit after conflict userId={} uniqueKey={}",
                        userId, request.uniqueKey());
                return mapToResult(existingAfterConflict.get(), List.of());
            }
            throw new ContentException("DUPLICATE_KEY_CONFLICT",
                    "concurrent duplicate key conflict for uniqueKey=" + request.uniqueKey());
        }
    }

    private static final java.util.Set<String> DRAFT_READY_STATUSES = java.util.Set.of("GENERATED", "CONTENT_READY");

    @Transactional
    public DraftResult createDraftFromDailyContent(String ilinkUserId, long dailyContentPlanId) {
        if (!StringUtils.hasText(ilinkUserId)) {
            return DraftResult.failure("INVALID_REQUEST", "ilinkUserId is required");
        }
        long userId = resolveUserId(ilinkUserId);
        log.info("createDraftFromDailyContent userId={} dailyContentPlanId={}", userId, dailyContentPlanId);

        DailyContentPlanRecord daily = dailyContentPlanRepository.findByIdAndUserId(dailyContentPlanId, userId)
                .orElseThrow(() -> new ContentException("DAILY_PLAN_NOT_FOUND_OR_FORBIDDEN",
                        "daily content plan not found or access denied id=" + dailyContentPlanId));

        if (!DRAFT_READY_STATUSES.contains(daily.status())) {
            return DraftResult.failure("INVALID_STATUS",
                    "daily content plan status must be GENERATED or CONTENT_READY, current=" + daily.status());
        }

        String uniqueKey = "draft_from_daily_" + dailyContentPlanId + "_" + userId;
        var existing = publishDraftRepository.findByUniqueKey(userId, uniqueKey);
        if (existing.isPresent()) {
            log.info("createDraftFromDailyContent idempotent hit userId={} draftId={}",
                    userId, existing.get().id());
            if (draftMediaGenerationService != null) {
                draftMediaGenerationService.queueAfterCommit(ilinkUserId, existing.get().id());
            }
            return mapToDraftResult(existing.get());
        }

        try {
            var draftRecord = publishDraftRepository.insert(userId, dailyContentPlanId,
                    daily.contentTitle(), daily.contentBody(), daily.topicTagsJson(),
                    daily.coverCopy(), uniqueKey);
            bindDailyMedia(draftRecord.id(), daily);
            if (draftMediaGenerationService != null) {
                draftMediaGenerationService.queueAfterCommit(ilinkUserId, draftRecord.id());
            }
            log.info("createDraftFromDailyContent created draftId={} userId={}", draftRecord.id(), userId);
            return mapToDraftResult(draftRecord);
        } catch (DuplicateKeyException e) {
            var existingAfterConflict = publishDraftRepository.findByUniqueKey(userId, uniqueKey);
            if (existingAfterConflict.isPresent()) {
                return mapToDraftResult(existingAfterConflict.get());
            }
            throw new ContentException("DUPLICATE_KEY_CONFLICT", "concurrent draft creation conflict");
        }
    }

    private DailyContentResult mapToResult(DailyContentPlanRecord record, List<String> warnings) {
        List<String> tags = parseJsonArray(record.topicTagsJson());
        List<String> prompts = parseJsonArray(record.imagePromptJson());
        List<String> urls = parseJsonArray(record.imageUrlsJson());
        return DailyContentResult.success(record.id(), record.weeklyPlanId(), record.planDate(),
                record.contentTitle(), record.contentBody(), tags, record.coverCopy(),
                prompts, urls, record.dishStepsJson(), record.nutritionDataJson(),
                record.ingredientsJson(),
                record.workoutContent(), record.videoScript(), record.voiceScript(),
                record.riskWarnings(), record.suggestedPublishTime(), record.status(),
                record.createdAt().toString(), warnings);
    }

    private DraftResult mapToDraftResult(com.example.ilinkbot.db.model.content.PublishDraftRecord record) {
        List<com.example.ilinkbot.db.model.content.PublishMediaRecord> mediaRecords =
                publishMediaRepository.findByDraftId(record.id());
        List<com.example.ilinkbot.model.content.dto.DraftResult.DraftMediaItem> mediaItems = mediaRecords.stream()
                .map(m -> new com.example.ilinkbot.model.content.dto.DraftResult.DraftMediaItem(
                        m.id(), m.mediaUrl(), m.imagePrompt(), m.mediaType(), m.sortOrder()))
                .toList();
        List<String> tags = parseJsonArray(record.topicTagsJson());
        return DraftResult.success(record.id(), record.dailyContentPlanId(),
                record.title(), record.body(), tags, record.coverCopy(),
                record.status(), record.platformType(), record.riskWarnings(),
                record.validationResult(), record.publishedUrl(),
                record.publishedAt() != null ? record.publishedAt().toString() : null,
                mediaItems, record.createdAt().toString(), record.updatedAt().toString());
    }

    /** 将每日内容中已经生成的图片地址一并复制到发布草稿。 */
    private void bindDailyMedia(long draftId, DailyContentPlanRecord daily) {
        List<String> imageUrls = parseJsonArray(daily.imageUrlsJson());
        if (imageUrls.isEmpty()) {
            return;
        }
        List<String> prompts = parseJsonArray(daily.imagePromptJson());
        for (int index = 0; index < imageUrls.size(); index++) {
            String prompt = index < prompts.size() ? prompts.get(index) : "";
            publishMediaRepository.insert(draftId, imageUrls.get(index), prompt, "IMAGE", index);
        }
        log.info("createDraftFromDailyContent media bound draftId={} mediaCount={}",
                draftId, imageUrls.size());
    }

    private List<String> parseJsonArray(String json) {
        if (!StringUtils.hasText(json) || "[]".equals(json)) return List.of();
        try {
            return com.alibaba.fastjson2.JSON.parseArray(json, String.class);
        } catch (Exception e) {
            return List.of();
        }
    }

    private long resolveUserId(String ilinkUserId) {
        try {
            return userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (Exception e) {
            throw new ContentException("USER_CONTEXT_REQUIRED",
                    "user resolution failed: " + e.getMessage());
        }
    }
}
