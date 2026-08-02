package com.example.ilinkbot.service.content;

import com.alibaba.fastjson2.JSON;
import com.example.ilinkbot.config.ImageGenerationModelProperties;
import com.example.ilinkbot.db.enums.MediaType;
import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.model.content.dto.DraftMediaBindRequest;
import com.example.ilinkbot.model.content.dto.DraftMediaGenerationResult;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.DraftResult.DraftMediaItem;
import com.example.ilinkbot.model.content.enums.DraftStatus;
import com.example.ilinkbot.model.image.generation.GeneratedImageResult;
import com.example.ilinkbot.service.image.ImageGenerationService;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import com.example.ilinkbot.storage.MediaStorageRequest;
import com.example.ilinkbot.storage.MediaStorageService;
import com.example.ilinkbot.storage.StoredMedia;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

/**
 * 负责把每日内容中的图片提示词转换为本地图片，并绑定到发布草稿。
 * <p>这里只负责准备媒体，不负责审核或发布；审核和小红书 MCP 发布仍由原流程控制。</p>
 */
@Slf4j
@Service
public class DraftMediaGenerationService {

    private static final String SINGLE_TEST_KEY_PREFIX = "single_test_note_";

    private static final Set<DraftStatus> GENERATABLE_STATUSES = Set.of(
            DraftStatus.GENERATING,
            DraftStatus.VALIDATION_FAILED,
            DraftStatus.FILL_FAILED,
            DraftStatus.PUBLISH_FAILED);

    private final BotUserResolver userResolver;
    private final DailyContentPlanRepository dailyContentPlanRepository;
    private final PublishDraftService publishDraftService;
    private final ImageGenerationService imageGenerationService;
    private final MediaStorageService mediaStorageService;
    private final ImageGenerationModelProperties imageProperties;
    private final WechatInteractionService wechatInteractionService;
    private final ThreadPoolTaskExecutor executor;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    public DraftMediaGenerationService(
            BotUserResolver userResolver,
            DailyContentPlanRepository dailyContentPlanRepository,
            PublishDraftService publishDraftService,
            ImageGenerationService imageGenerationService,
            MediaStorageService mediaStorageService,
            ImageGenerationModelProperties imageProperties,
            WechatInteractionService wechatInteractionService,
            @Qualifier("imageGenerationExecutor") ThreadPoolTaskExecutor executor) {
        this.userResolver = userResolver;
        this.dailyContentPlanRepository = dailyContentPlanRepository;
        this.publishDraftService = publishDraftService;
        this.imageGenerationService = imageGenerationService;
        this.mediaStorageService = mediaStorageService;
        this.imageProperties = imageProperties;
        this.wechatInteractionService = wechatInteractionService;
        this.executor = executor;
    }

    /** 在草稿事务提交后排队，避免异步线程读取到尚未提交的草稿。 */
    public void queueAfterCommit(String ilinkUserId, long draftId) {
        Runnable submit = () -> {
            try {
                queue(ilinkUserId, draftId);
            } catch (RuntimeException exception) {
                log.error("draft media generation queue failed draftId={}", draftId, exception);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit.run();
                }
            });
        } else {
            submit.run();
        }
    }

    /** 提交一个异步图片生成任务，接口立即返回，客户端通过草稿查询接口查看 mediaItems。 */
    public DraftMediaGenerationResult queue(String ilinkUserId, long draftId) {
        DraftResult draft = publishDraftService.getDraft(ilinkUserId, draftId);
        if (draft == null || !draft.success()) {
            return DraftMediaGenerationResult.failure(
                    draft == null ? "DRAFT_NOT_FOUND" : draft.errorCode(),
                    draft == null ? "draft not found" : draft.errorMessage());
        }

        List<String> prompts = loadPrompts(ilinkUserId, draft);
        if (prompts.isEmpty()) {
            return DraftMediaGenerationResult.failure(
                    "IMAGE_PROMPTS_REQUIRED", "daily content does not contain image prompts");
        }
        if (!isGeneratableStatus(draft.status())) {
            return DraftMediaGenerationResult.failure(
                    "DRAFT_MEDIA_GENERATION_INVALID_STATUS",
                    "cannot generate media from draft status " + draft.status());
        }

        int existingCount = draft.mediaItems() == null ? 0 : draft.mediaItems().size();
        if (existingCount >= prompts.size()) {
            return DraftMediaGenerationResult.alreadyCompleted(draftId, existingCount, draft);
        }

        String key = ilinkUserId + ":" + draftId;
        if (!inFlight.add(key)) {
            return DraftMediaGenerationResult.queued(draftId, prompts.size(), draft);
        }
        try {
            executor.execute(() -> {
                try {
                    generateAndBind(ilinkUserId, draftId, prompts);
                } finally {
                    inFlight.remove(key);
                }
            });
        } catch (RejectedExecutionException exception) {
            inFlight.remove(key);
            log.warn("draft media generation queue is full draftId={}", draftId);
            return DraftMediaGenerationResult.failure(
                    "DRAFT_MEDIA_GENERATION_QUEUE_FULL", "image generation queue is full");
        }
        log.info("draft media generation queued draftId={} promptCount={} model={}",
                draftId, prompts.size(), imageProperties.getModel());
        return DraftMediaGenerationResult.queued(draftId, prompts.size(), draft);
    }

    private void generateAndBind(String ilinkUserId, long draftId, List<String> prompts) {
        long start = System.currentTimeMillis();
        List<String> storedPaths = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (int index = 0; index < prompts.size(); index++) {
            String prompt = prompts.get(index);
            GeneratedImageResult generated = imageGenerationService.generateImage(prompt, null);
            if (generated == null || !generated.success() || generated.image() == null) {
                String message = generated == null ? "empty image generation result" : generated.errorMessage();
                errors.add("image[" + index + "]: " + safeMessage(message));
                continue;
            }
            try {
                StoredMedia stored = mediaStorageService.store(new MediaStorageRequest(
                        generated.image().bytes(), MediaType.GENERATED_IMAGE,
                        generated.image().mimeType(), Instant.now()));
                storedPaths.add(stored.relativeStoragePath());
            } catch (RuntimeException exception) {
                errors.add("image[" + index + "]: local media storage failed");
                log.error("draft media storage failed draftId={} index={}", draftId, index, exception);
            }
        }

        if (!errors.isEmpty() || storedPaths.size() != prompts.size()) {
            deleteStoredPaths(storedPaths);
            recordFailure(ilinkUserId, draftId, errors);
            log.warn("draft media generation failed draftId={} generated={} requested={} elapsedMs={}",
                    draftId, storedPaths.size(), prompts.size(), System.currentTimeMillis() - start);
            return;
        }

        DraftMediaBindRequest request = new DraftMediaBindRequest(storedPaths, prompts);
        DraftResult bound = publishDraftService.bindDraftMedia(ilinkUserId, draftId, request);
        if (bound == null || !bound.success()) {
            deleteStoredPaths(storedPaths);
            recordFailure(ilinkUserId, draftId,
                    List.of(bound == null ? "media bind returned empty result" : bound.errorMessage()));
            return;
        }

        updateDailyImageUrls(ilinkUserId, bound, storedPaths);
        notifyMediaReady(ilinkUserId, bound, storedPaths.size());
        log.info("draft media generation completed draftId={} mediaCount={} model={} elapsedMs={}",
                draftId, storedPaths.size(), imageProperties.getModel(), System.currentTimeMillis() - start);
    }

    private void updateDailyImageUrls(String ilinkUserId, DraftResult draft, List<String> storedPaths) {
        if (draft.dailyContentPlanId() == null) {
            return;
        }
        long userId = resolveUserId(ilinkUserId);
        dailyContentPlanRepository.findByIdAndUserId(draft.dailyContentPlanId(), userId)
                .ifPresent(plan -> dailyContentPlanRepository.updateImageUrls(
                        plan.id(), JSON.toJSONString(storedPaths)));
    }

    private void recordFailure(String ilinkUserId, long draftId, List<String> errors) {
        String message = errors == null || errors.isEmpty()
                ? "image generation failed" : String.join("; ", errors);
        try {
            publishDraftService.recordMediaGenerationFailure(ilinkUserId, draftId, message);
        } catch (RuntimeException exception) {
            log.error("record draft media generation failure failed draftId={}", draftId, exception);
        }
    }

    /**
     * 配图已经写入草稿后再通知用户，避免图片模型尚在执行时提前发送成功提示。
     * 通知发送失败不影响草稿和本地媒体的既有成功状态，用户仍可稍后查询或确认发布。
     */
    void notifyMediaReady(String ilinkUserId, DraftResult draft, int mediaCount) {
        long draftId = draft.draftId() == null ? 0L : draft.draftId();
        if (!isSingleTestDraft(ilinkUserId, draft)) {
            log.info("draft media ready notification skipped draftId={} reason=NOT_SINGLE_TEST",
                    draftId);
            return;
        }
        String notice = "配图已生成（共" + mediaCount + "张），可以确认发布了。\n"
                + "回复“确认立即发布”即可发布到小红书。";
        try {
            boolean sent = wechatInteractionService.sendTextWithResult(ilinkUserId, notice);
            log.info("draft media ready notification draftId={} userHash={} sent={}",
                    draftId, Integer.toHexString(ilinkUserId.hashCode()), sent);
        } catch (RuntimeException exception) {
            log.warn("draft media ready notification failed draftId={} userHash={} exceptionType={}",
                    draftId, Integer.toHexString(ilinkUserId.hashCode()), exception.getClass().getSimpleName());
        }
    }

    /** Only the single-note test workflow waits for an explicit publish confirmation. */
    private boolean isSingleTestDraft(String ilinkUserId, DraftResult draft) {
        if (draft == null || draft.dailyContentPlanId() == null) return false;
        long userId = resolveUserId(ilinkUserId);
        return dailyContentPlanRepository.findByIdAndUserId(draft.dailyContentPlanId(), userId)
                .map(DailyContentPlanRecord::uniqueKey)
                .filter(StringUtils::hasText)
                .map(key -> key.startsWith(SINGLE_TEST_KEY_PREFIX))
                .orElse(false);
    }

    private List<String> loadPrompts(String ilinkUserId, DraftResult draft) {
        if (draft.dailyContentPlanId() == null) {
            return List.of();
        }
        long userId = resolveUserId(ilinkUserId);
        return dailyContentPlanRepository.findByIdAndUserId(draft.dailyContentPlanId(), userId)
                .map(DailyContentPlanRecord::imagePromptJson)
                .map(this::parseJsonArray)
                .orElse(List.of());
    }

    private List<String> parseJsonArray(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return JSON.parseArray(json, String.class).stream()
                    .filter(StringUtils::hasText)
                    .toList();
        } catch (RuntimeException exception) {
            return List.of();
        }
    }

    private boolean isGeneratableStatus(String status) {
        try {
            return GENERATABLE_STATUSES.contains(DraftStatus.valueOf(status));
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private long resolveUserId(String ilinkUserId) {
        return userResolver.requireDatabaseUserId(ilinkUserId);
    }

    private String safeMessage(String message) {
        if (!StringUtils.hasText(message)) {
            return "image model returned an unknown error";
        }
        String trimmed = message.trim();
        return trimmed.length() > 160 ? trimmed.substring(0, 160) : trimmed;
    }

    private void deleteStoredPaths(List<String> paths) {
        for (String path : paths) {
            try {
                mediaStorageService.delete(path);
            } catch (RuntimeException exception) {
                log.warn("cleanup generated media failed path={}", path, exception);
            }
        }
    }
}
