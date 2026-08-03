package com.example.ilinkbot.service.blogger;

import com.alibaba.fastjson2.JSONObject;
import com.example.ilinkbot.db.repository.content.PublishDraftRepository;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.db.repository.content.WeeklyPlanRepository;
import com.example.ilinkbot.model.blogger.SingleNoteWorkflowResult;
import com.example.ilinkbot.model.blogger.XiaohongshuPublishOptions;
import com.example.ilinkbot.model.blogger.XiaohongshuPublishResult;
import com.example.ilinkbot.model.content.dto.DraftApproveRequest;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.enums.ContentCategory;
import com.example.ilinkbot.model.content.enums.DraftStatus;
import com.example.ilinkbot.model.content.dto.GenerateContentRequest;
import com.example.ilinkbot.service.content.DailyContentService;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 为联调提供一条最短的单篇小红书发布链路。
 *
 * <p>准备阶段只生成内容、图片和待审核草稿；只有收到明确确认后才调用 MCP，
 * 防止模型把“帮我准备”误当成“立即发布”。临时 weekly_plan 只是复用现有内容生成表，
 * 不会改变用户的正式周计划。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SingleNotePublishingService {

    private static final String TEST_KEY_PREFIX = "single_test_note_";
    private static final String OP_PREPARE = "PREPARE_TEST_NOTE";
    private static final String OP_CONFIRM = "CONFIRM_TEST_NOTE";
    private static final String OP_STATUS = "STATUS_TEST_NOTE";

    private final BotUserResolver userResolver;
    private final WeeklyPlanRepository weeklyPlanRepository;
    private final DailyContentService dailyContentService;
    private final DailyContentPlanRepository dailyContentPlanRepository;
    private final PublishDraftRepository publishDraftRepository;
    private final PublishDraftService publishDraftService;
    private final XiaohongshuMcpPublishService mcpPublishService;
    private final WechatInteractionService wechatInteractionService;

    /** 生成一篇测试草稿并启动配图任务，不调用小红书 MCP。 */
    public SingleNoteWorkflowResult prepare(String ilinkUserId, String topic) {
        if (!StringUtils.hasText(ilinkUserId)) {
            return SingleNoteWorkflowResult.failure(OP_PREPARE, "USER_CONTEXT_REQUIRED", "缺少用户上下文");
        }
        if (!StringUtils.hasText(topic)) {
            return SingleNoteWorkflowResult.failure(OP_PREPARE, "TOPIC_REQUIRED", "请告诉我测试笔记的主题");
        }
        String normalizedTopic = topic.trim();
        if (normalizedTopic.length() > 200) {
            return SingleNoteWorkflowResult.failure(OP_PREPARE, "TOPIC_TOO_LONG", "测试主题不能超过200字");
        }

        try {
            long userId = userResolver.requireDatabaseUserId(ilinkUserId);
            String suffix = OffsetDateTime.now().toEpochSecond() + "_" + UUID.randomUUID().toString().substring(0, 8);
            String uniqueKey = TEST_KEY_PREFIX + suffix;
            String planDate = LocalDate.now().toString();

            // 复用正式内容生成提示词，把单篇主题作为最小的周计划上下文传入。
            String dietContext = new JSONObject()
                    .fluentPut("testTopic", normalizedTopic)
                    .fluentPut("instruction", "只生成一篇用于联调的小红书健康内容")
                    .toJSONString();
            var weekly = weeklyPlanRepository.insert(userId, planDate, dietContext,
                    "{}", "[]", "[]", "单篇测试发布", null, uniqueKey);
            var daily = dailyContentService.generateDailyContent(new GenerateContentRequest(
                    ilinkUserId, weekly.id(), planDate, ContentCategory.OTHER, uniqueKey));
            if (daily == null || !daily.success()) {
                return SingleNoteWorkflowResult.failure(OP_PREPARE,
                        daily == null ? "CONTENT_GENERATION_FAILED" : daily.errorCode(),
                        daily == null ? "测试笔记内容生成失败" : daily.errorMessage());
            }
            if (daily.imagePrompts() == null || daily.imagePrompts().isEmpty()) {
                return SingleNoteWorkflowResult.failure(OP_PREPARE,
                        "IMAGE_PROMPT_REQUIRED", "测试笔记没有生成有效的配图描述");
            }
            dailyContentPlanRepository.updateImagePrompts(
                    daily.planId(), com.alibaba.fastjson2.JSON.toJSONString(List.of(daily.imagePrompts().getFirst())));

            DraftResult draft = dailyContentService.createDraftFromDailyContent(ilinkUserId, daily.planId());
            if (draft == null || !draft.success()) {
                return SingleNoteWorkflowResult.failure(OP_PREPARE,
                        draft == null ? "DRAFT_CREATION_FAILED" : draft.errorCode(),
                        draft == null ? "测试草稿创建失败" : draft.errorMessage());
            }
            log.info("流程=单篇测试笔记 步骤=草稿已生成 draftId={} userHash={} status={}，等待图片任务完成",
                    draft.draftId(), mask(ilinkUserId), draft.status());
            return result(OP_PREPARE, draft);
        } catch (RuntimeException exception) {
            log.warn("流程=单篇测试笔记 步骤=准备失败 userHash={} exceptionType={}",
                    mask(ilinkUserId), exception.getClass().getSimpleName());
            return SingleNoteWorkflowResult.failure(OP_PREPARE, "TEST_NOTE_PREPARE_FAILED", "测试笔记准备失败，请查看服务日志");
        }
    }

    /** 查询最近一篇单篇测试草稿，不执行发布。 */
    public SingleNoteWorkflowResult status(String ilinkUserId, Long draftId) {
        try {
            DraftResult draft = loadDraft(ilinkUserId, draftId);
            return draft == null
                    ? SingleNoteWorkflowResult.failure(OP_STATUS, "TEST_NOTE_NOT_FOUND", "没有找到待处理的测试笔记")
                    : result(OP_STATUS, draft);
        } catch (RuntimeException exception) {
            log.warn("流程=单篇测试笔记 步骤=查询失败 userHash={} exceptionType={}",
                    mask(ilinkUserId), exception.getClass().getSimpleName());
            return SingleNoteWorkflowResult.failure(OP_STATUS, "TEST_NOTE_STATUS_FAILED", "测试笔记状态查询失败");
        }
    }

    /** 用户明确确认后，校验草稿并调用小红书 MCP 发布。 */
    public SingleNoteWorkflowResult confirm(String ilinkUserId, Long draftId, Boolean confirmed) {
        if (!Boolean.TRUE.equals(confirmed)) {
            return SingleNoteWorkflowResult.failure(OP_CONFIRM, "CONFIRMATION_REQUIRED", "未收到明确确认，本次不会发布");
        }
        try {
            DraftResult draft = loadDraft(ilinkUserId, draftId);
            if (draft == null) {
                return SingleNoteWorkflowResult.failure(OP_CONFIRM, "TEST_NOTE_NOT_FOUND", "没有找到待发布的测试笔记");
            }
            if (draft.mediaItems() == null || draft.mediaItems().isEmpty()) {
                return result(OP_CONFIRM, draft);
            }

            DraftResult ready = draft;
            DraftStatus status = DraftStatus.valueOf(draft.status());
            if (status == DraftStatus.GENERATING) {
                ready = publishDraftService.submitDraft(ilinkUserId, draft.draftId());
                if (!ready.success()) return result(OP_CONFIRM, ready);
                status = DraftStatus.valueOf(ready.status());
            }
            if (status == DraftStatus.VALIDATION_FAILED || status == DraftStatus.FILL_FAILED
                    || status == DraftStatus.PUBLISH_FAILED) {
                return SingleNoteWorkflowResult.failure(OP_CONFIRM, "TEST_NOTE_NOT_READY",
                        "测试草稿当前状态为" + status + "，请先重新生成或查询状态");
            }
            if (status == DraftStatus.WAITING_APPROVAL) {
                ready = publishDraftService.approve(ilinkUserId, draft.draftId(),
                        new DraftApproveRequest(true, "用户确认单篇测试发布"));
                if (!ready.success()) return result(OP_CONFIRM, ready);
            }

            // 测试发布不强制勾选原创声明。该声明会触发额外的网页确认弹窗，
            // 用户未明确要求时不应阻塞基础的图文发布流程。
            XiaohongshuPublishResult published = mcpPublishService.publish(
                    ilinkUserId, draft.draftId(), new XiaohongshuPublishOptions("公开可见", false, null, List.of()));
            if (!published.success()) {
                notifyPublishResult(ilinkUserId,
                        "单篇测试笔记发布失败：" + published.errorCode());
                return SingleNoteWorkflowResult.failure(OP_CONFIRM,
                        published.errorCode(), published.errorMessage());
            }
            DraftResult finalDraft = publishDraftService.getDraft(ilinkUserId, draft.draftId());
            notifyPublishResult(ilinkUserId, successNotice(draft.title(), published.publishedUrl()));
            log.info("流程=单篇测试笔记 步骤=MCP发布完成 draftId={} userHash={}",
                    draft.draftId(), mask(ilinkUserId));
            return result(OP_CONFIRM, finalDraft);
        } catch (RuntimeException exception) {
            log.warn("流程=单篇测试笔记 步骤=确认发布失败 userHash={} exceptionType={}",
                    mask(ilinkUserId), exception.getClass().getSimpleName());
            notifyPublishResult(ilinkUserId, "单篇测试笔记发布失败，请稍后重试或查看服务日志");
            return SingleNoteWorkflowResult.failure(OP_CONFIRM, "TEST_NOTE_PUBLISH_FAILED", "测试笔记发布失败，请查看服务日志");
        }
    }

    /** 发布结果由服务直发微信，避免大模型后续回复失败时用户收不到任何反馈。 */
    private void notifyPublishResult(String ilinkUserId, String text) {
        try {
            wechatInteractionService.sendText(ilinkUserId, text);
        } catch (RuntimeException exception) {
            log.warn("单篇测试笔记发布结果通知发送失败 userHash={} 原因={}",
                    mask(ilinkUserId), exception.getMessage());
        }
    }

    private String successNotice(String title, String publishedUrl) {
        String base = StringUtils.hasText(title)
                ? "单篇测试笔记发布成功：" + title
                : "单篇测试笔记发布成功";
        return StringUtils.hasText(publishedUrl) ? base + "\n链接：" + publishedUrl : base;
    }

    private DraftResult loadDraft(String ilinkUserId, Long draftId) {
        if (!StringUtils.hasText(ilinkUserId)) return null;
        if (draftId != null) {
            DraftResult result = publishDraftService.getDraft(ilinkUserId, draftId);
            return result.success() ? result : null;
        }
        long userId = userResolver.requireDatabaseUserId(ilinkUserId);
        return publishDraftRepository.findLatestSingleTestByUserId(userId)
                .map(record -> record.id())
                .map(id -> publishDraftService.getDraft(ilinkUserId, id))
                .orElse(null);
    }

    private SingleNoteWorkflowResult result(String operation, DraftResult draft) {
        if (draft == null) return SingleNoteWorkflowResult.failure(operation, "DRAFT_NOT_FOUND", "测试草稿不存在");
        int mediaCount = draft.mediaItems() == null ? 0 : draft.mediaItems().size();
        // 单篇测试流程只要求一张配图。数据库仍保留 GENERATING 供后续提交状态迁移使用；
        // 工具查询则应如实告诉模型配图已经完成，避免把已生成媒体误报为处理中。
        String displayStatus = DraftStatus.GENERATING.name().equals(draft.status()) && mediaCount > 0
                ? "READY_FOR_CONFIRMATION"
                : draft.status();
        return new SingleNoteWorkflowResult(draft.success(), operation, displayStatus, draft.draftId(),
                draft.title(), draft.body(), draft.topicTags(),
                mediaCount,
                draft.errorCode(), draft.errorMessage());
    }

    private String mask(String value) {
        return value == null ? "unknown" : Integer.toHexString(value.hashCode());
    }
}
