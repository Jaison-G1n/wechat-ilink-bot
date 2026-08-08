package com.example.ilinkbot.service.weekly;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import com.example.ilinkbot.db.model.content.WeeklyPublishTaskRecord;
import com.example.ilinkbot.db.repository.content.WeeklyPlanRepository;
import com.example.ilinkbot.db.repository.content.WeeklyPublishTaskRepository;
import com.example.ilinkbot.model.blogger.XiaohongshuPublishOptions;
import com.example.ilinkbot.model.content.dto.DailyContentResult;
import com.example.ilinkbot.model.content.dto.DraftApproveRequest;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.GenerateContentRequest;
import com.example.ilinkbot.model.content.enums.ContentCategory;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.recipe.MenuItem;
import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.weekly.WeeklyDayPlan;
import com.example.ilinkbot.model.weekly.WeeklyMenuGenerationResult;
import com.example.ilinkbot.model.weekly.WeeklyWorkflowResult;
import com.example.ilinkbot.service.blogger.XiaohongshuMcpPublishService;
import com.example.ilinkbot.service.content.DailyContentService;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 七日健康菜单和小红书定时发布的确定性编排层。
 * 模型负责决定何时调用本服务，业务规则和确认闸门由这里执行。
 */
@Slf4j
@Service
public class WeeklyHealthPublishingService {

    private static final String TIMEZONE = "Asia/Shanghai";
    private static final int DAYS = 7;
    private static final DateTimeFormatter DATE_TIME_FORMAT = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final BotUserResolver userResolver;
    private final PantryService pantryService;
    private final WeeklyPlanRepository weeklyPlanRepository;
    private final WeeklyPublishTaskRepository taskRepository;
    private final DailyContentService dailyContentService;
    private final PublishDraftService publishDraftService;
    private final XiaohongshuMcpPublishService mcpPublishService;
    private final WeeklyProgressNotificationService notificationService;
    private final WeeklyMenuGenerationService weeklyMenuGenerationService;
    private final ExecutorService executor;

    public WeeklyHealthPublishingService(BotUserResolver userResolver,
            PantryService pantryService,
            WeeklyPlanRepository weeklyPlanRepository,
            WeeklyPublishTaskRepository taskRepository,
            DailyContentService dailyContentService,
            PublishDraftService publishDraftService,
            XiaohongshuMcpPublishService mcpPublishService,
            WeeklyProgressNotificationService notificationService,
            WeeklyMenuGenerationService weeklyMenuGenerationService,
            @Qualifier("weeklyPublishExecutor") ExecutorService executor) {
        this.userResolver = userResolver;
        this.pantryService = pantryService;
        this.weeklyPlanRepository = weeklyPlanRepository;
        this.taskRepository = taskRepository;
        this.dailyContentService = dailyContentService;
        this.publishDraftService = publishDraftService;
        this.mcpPublishService = mcpPublishService;
        this.notificationService = notificationService;
        this.weeklyMenuGenerationService = weeklyMenuGenerationService;
        this.executor = executor;
    }

    /** 生成七天菜单并保存待确认任务，不创建草稿也不发布。 */
    public WeeklyWorkflowResult prepare(String ilinkUserId, Integer peopleCount, BigDecimal budget,
            String dietaryRestrictions, String weekStart, String publishTime) {
        return prepare(ilinkUserId, peopleCount, budget, dietaryRestrictions, weekStart, publishTime, false, List.of());
    }

    /**
     * Builds a new plan when the user explicitly asks to regenerate it. Normal
     * requests remain idempotent for the same user, Monday and parameters, while
     * regeneration receives a fresh key and cannot silently reuse an already scheduled plan.
     */
    public WeeklyWorkflowResult prepare(String ilinkUserId, Integer peopleCount, BigDecimal budget,
            String dietaryRestrictions, String weekStart, String publishTime, boolean forceRegenerate) {
        return prepare(ilinkUserId, peopleCount, budget, dietaryRestrictions, weekStart, publishTime,
                forceRegenerate, List.of());
    }

    /**
     * Builds a new plan when the user explicitly asks to regenerate it. Normal
     * requests remain idempotent for the same user and Monday, while regeneration
     * receives a fresh key and cannot silently reuse an already scheduled plan.
     * spokenPantryNames 来自用户原话（如“冰箱还有鸡胸肉”），只参与本次菜单规划，
     * 不写入库存、不扣减库存。
     */
    public WeeklyWorkflowResult prepare(String ilinkUserId, Integer peopleCount, BigDecimal budget,
            String dietaryRestrictions, String weekStart, String publishTime, boolean forceRegenerate,
            List<String> spokenPantryNames) {
        long userId;
        try {
            userId = userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (RuntimeException exception) {
            return WeeklyWorkflowResult.failure("PREPARE", "USER_CONTEXT_REQUIRED", exception.getMessage(), List.of());
        }
        List<String> missing = new ArrayList<>();
        if (peopleCount == null) missing.add("peopleCount");
        if (budget == null) missing.add("budget");
        if (!StringUtils.hasText(weekStart)) missing.add("weekStart");
        if (!missing.isEmpty()) {
            return WeeklyWorkflowResult.failure("PREPARE", "MISSING_REQUIRED_FIELDS",
                    "请补充人数、预算和周一日期（YYYY-MM-DD）", missing);
        }
        if (peopleCount <= 0) return WeeklyWorkflowResult.failure("PREPARE", "INVALID_PEOPLE_COUNT", "人数必须大于0", List.of());
        if (budget.signum() < 0) return WeeklyWorkflowResult.failure("PREPARE", "INVALID_BUDGET", "预算不能为负数", List.of());

        LocalDate start;
        try {
            start = LocalDate.parse(weekStart);
        } catch (DateTimeParseException exception) {
            return WeeklyWorkflowResult.failure("PREPARE", "INVALID_WEEK_START", "周一日期必须是 YYYY-MM-DD", List.of("weekStart"));
        }
        if (start.getDayOfWeek().getValue() != 1) {
            return WeeklyWorkflowResult.failure("PREPARE", "WEEK_START_MUST_BE_MONDAY", "周计划需要从周一开始，例如 2026-08-10。", List.of("weekStart"));
        }
        if (StringUtils.hasText(publishTime) && !validTime(publishTime)) {
            return WeeklyWorkflowResult.failure("PREPARE", "INVALID_PUBLISH_TIME", "发布时间必须是 HH:mm", List.of("publishTime"));
        }

        String uniqueKey = "wechat_weekly_health_" + userId + "_" + start
                + "_" + paramsFingerprint(peopleCount, budget, dietaryRestrictions, publishTime);
        if (forceRegenerate) {
            uniqueKey = uniqueKey + "_regenerate_" + System.currentTimeMillis();
        }
        OptionalPlan existing = existingPlan(userId, uniqueKey);
        if (existing.task() != null && !"FAILED".equals(existing.task().status())) {
            return resultFrom(existing.plan(), existing.task(), null, budget, List.of());
        }
        if (existing.task() != null && "FAILED".equals(existing.task().status())) {
            uniqueKey = uniqueKey + "_retry_" + System.currentTimeMillis();
        }

        List<PantryItem> pantry = new ArrayList<>(pantry(userId));
        appendSpokenPantry(pantry, spokenPantryNames);
        WeeklyMenuGenerationResult generated = weeklyMenuGenerationService.generate(
                start, peopleCount, budget, dietaryRestrictions, pantry);
        if (!generated.success()) {
            return WeeklyWorkflowResult.failure("PREPARE", generated.errorCode(), generated.errorMessage(), List.of());
        }
        List<WeeklyDayPlan> dayPlans = generated.days();

        WeeklyPlanRecord plan = weeklyPlanRepository.insert(userId, start.toString(),
                dietJson(dayPlans, null), "{}", topics(start),
                "[]", strategyJson(null, budget, publishTime, peopleCount, dietaryRestrictions),
                null, uniqueKey);
        WeeklyPublishTaskRecord task;
        try {
            task = taskRepository.insert(userId, plan.id(), publishTime == null ? "" : publishTime,
                    TIMEZONE, uniqueKey);
        } catch (DuplicateKeyException exception) {
            task = taskRepository.findByPlanIdAndUserId(plan.id(), userId).orElseThrow();
        }
        log.info("流程=周计划 步骤=七天菜单准备完成 userId={} planId={} taskId={} days={} budget={}",
                userId, plan.id(), task.id(), DAYS, budget);
        return resultFrom(plan, task, null, budget, dayPlans, null, true);
    }

    /** Regenerates a pending menu with the user's explicit adjustment while keeping the publish gate closed. */
    public WeeklyWorkflowResult adjust(String ilinkUserId, Long weeklyPlanId, String adjustmentRequest) {
        if (!StringUtils.hasText(adjustmentRequest)) {
            return WeeklyWorkflowResult.failure("ADJUST", "ADJUSTMENT_REQUIRED",
                    "请说明要调整的日期、菜品或饮食要求", List.of("adjustmentRequest"));
        }
        long userId;
        try {
            userId = userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (RuntimeException exception) {
            return WeeklyWorkflowResult.failure("ADJUST", "USER_CONTEXT_REQUIRED", exception.getMessage(), List.of());
        }
        WeeklyPublishTaskRecord task = weeklyPlanId == null
                ? taskRepository.findLatestPending(userId).orElse(null)
                : taskRepository.findByPlanIdAndUserId(weeklyPlanId, userId).orElse(null);
        if (task == null) {
            return WeeklyWorkflowResult.failure("ADJUST", "WEEKLY_TASK_NOT_FOUND",
                    "没有找到可调整的周计划", List.of());
        }
        if (!"AWAITING_CONFIRMATION".equals(task.status())) {
            return WeeklyWorkflowResult.failure("ADJUST", "WEEKLY_TASK_NOT_ADJUSTABLE",
                    "只有等待确认的周计划可以调整，当前状态：" + task.status(), List.of());
        }
        WeeklyPlanRecord plan = weeklyPlanRepository.findByIdAndUserId(task.weeklyPlanId(), userId).orElse(null);
        if (plan == null) {
            return WeeklyWorkflowResult.failure("ADJUST", "WEEKLY_PLAN_NOT_FOUND", "周计划不存在", List.of());
        }
        JSONObject strategy;
        try {
            strategy = JSONObject.parseObject(plan.contentStrategy());
        } catch (RuntimeException exception) {
            strategy = null;
        }
        Integer peopleCount = strategy == null ? null : strategy.getInteger("peopleCount");
        BigDecimal budget = strategy == null ? null : strategy.getBigDecimal("budget");
        String publishTime = strategy == null ? null : strategy.getString("publishTime");
        String restrictions = strategy == null ? null : strategy.getString("dietaryRestrictions");
        if (peopleCount == null || budget == null) {
            return WeeklyWorkflowResult.failure("ADJUST", "WEEKLY_PLAN_PARAMETERS_MISSING",
                    "旧计划缺少人数或预算，请重新发送完整的一周菜单要求", List.of("peopleCount", "budget"));
        }
        String adjustedRequirements = StringUtils.hasText(restrictions)
                ? restrictions + "；本次菜单调整要求：" + adjustmentRequest.trim()
                : "本次菜单调整要求：" + adjustmentRequest.trim();
        log.info("流程=周计划 步骤=根据用户要求重新生成菜单 userId={} planId={} 调整字符数={}",
                userId, plan.id(), adjustmentRequest.trim().length());
        return prepare(ilinkUserId, peopleCount, budget, adjustedRequirements,
                plan.planWeekStart(), publishTime, true);
    }

    /** 用户明确确认后立即返回，七天内容生成和 MCP 调用在后台执行。 */
    public WeeklyWorkflowResult confirm(String ilinkUserId, Long weeklyPlanId, Boolean confirmed, String publishTime) {
        long userId;
        try {
            userId = userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (RuntimeException exception) {
            return WeeklyWorkflowResult.failure("CONFIRM", "USER_CONTEXT_REQUIRED", exception.getMessage(), List.of());
        }
        WeeklyPublishTaskRecord task = weeklyPlanId == null
                ? taskRepository.findLatest(userId).orElse(null)
                : taskRepository.findByPlanIdAndUserId(weeklyPlanId, userId).orElse(null);
        if (task == null) return WeeklyWorkflowResult.failure("CONFIRM", "WEEKLY_TASK_NOT_FOUND", "没有待确认的周计划", List.of());
        if ("PREPARING".equals(task.status()) || "SCHEDULED".equals(task.status())) {
            return resultFrom(weeklyPlanRepository.findByIdAndUserId(task.weeklyPlanId(), userId).orElse(null),
                    task, null, null, List.of());
        }
        if (!"AWAITING_CONFIRMATION".equals(task.status())) {
            return WeeklyWorkflowResult.failure("CONFIRM", "WEEKLY_TASK_NOT_CONFIRMABLE",
                    "当前周计划状态不能确认发布：" + task.status(), List.of());
        }
        if (!Boolean.TRUE.equals(confirmed)) {
            taskRepository.updateStatus(task.id(), "CANCELLED", "用户取消周计划发布");
            return new WeeklyWorkflowResult(true, "CONFIRM", "CANCELLED", task.id(), task.weeklyPlanId(),
                    null, null, null, null, false, 0, List.of(), List.of(), List.of(), null, "已取消周计划发布");
        }
        String effectiveTime = StringUtils.hasText(publishTime) ? publishTime : task.publishTime();
        if (!validTime(effectiveTime)) {
            return WeeklyWorkflowResult.failure("CONFIRM", "PUBLISH_TIME_REQUIRED", "请提供每天发布时间，例如 20:00", List.of("publishTime"));
        }
        if (!publishWindowValid(task.weeklyPlanId(), userId, effectiveTime)) {
            return WeeklyWorkflowResult.failure("CONFIRM", "PUBLISH_WINDOW_INVALID",
                    "小红书定时发布只能安排在未来 1 小时到 14 天内，建议换成更近的一周。", List.of("publishTime"));
        }
        taskRepository.updatePublishTime(task.id(), effectiveTime);
        taskRepository.updateStatus(task.id(), "PREPARING", "");
        executor.submit(() -> runPublishTask(ilinkUserId, task.id(), effectiveTime));
        log.info("流程=周计划 步骤=用户确认并进入后台发布 userId={} taskId={} planId={} publishTime={}",
                userId, task.id(), task.weeklyPlanId(), effectiveTime);
        return new WeeklyWorkflowResult(true, "CONFIRM", "PREPARING", task.id(), task.weeklyPlanId(),
                null, null, null, null, false, DAYS, List.of(), List.of(), List.of(), null,
                "已确认，正在后台生成七篇内容并安排定时发布");
    }

    /** Compatibility entry point that now enforces menu preview before any publishing work. */
    public WeeklyWorkflowResult startPublishing(String ilinkUserId, Integer peopleCount, BigDecimal budget,
            String dietaryRestrictions, String weekStart, String publishTime, boolean forceRegenerate) {
        log.info("流程=周计划 步骤=发布请求转为菜单预览 等待用户确认=true");
        return prepare(ilinkUserId, peopleCount, budget, dietaryRestrictions,
                weekStart, publishTime, forceRegenerate);
    }

    /** 用户主动取消周计划发布：待确认或后台运行中的任务标记为 CANCELLED，后台循环会在下一步停止。 */
    public WeeklyWorkflowResult cancel(String ilinkUserId, Long weeklyPlanId) {
        long userId;
        try {
            userId = userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (RuntimeException exception) {
            return WeeklyWorkflowResult.failure("CANCEL", "USER_CONTEXT_REQUIRED", exception.getMessage(), List.of());
        }
        WeeklyPublishTaskRecord task = weeklyPlanId == null
                ? taskRepository.findLatestPending(userId).orElse(null)
                : taskRepository.findByPlanIdAndUserId(weeklyPlanId, userId).orElse(null);
        if (task == null) {
            return WeeklyWorkflowResult.failure("CANCEL", "WEEKLY_TASK_NOT_FOUND",
                    "没有找到可取消的周计划发布任务", List.of());
        }
        if ("SCHEDULED".equals(task.status())) {
            return WeeklyWorkflowResult.failure("CANCEL", "WEEKLY_TASK_ALREADY_SCHEDULED",
                    "该周计划已排定发布，无法撤销已提交到小红书的定时发布", List.of());
        }
        if ("FAILED".equals(task.status())) {
            return new WeeklyWorkflowResult(true, "CANCEL", "FAILED", task.id(), task.weeklyPlanId(),
                    null, null, null, null, false, 0, List.of(), List.of(), List.of(), null,
                    "该周计划任务已结束（FAILED），无需取消");
        }
        if ("CANCELLED".equals(task.status())) {
            return new WeeklyWorkflowResult(true, "CANCEL", "CANCELLED", task.id(), task.weeklyPlanId(),
                    null, null, null, null, false, 0, List.of(), List.of(), List.of(), null,
                    "该周计划发布已取消");
        }
        taskRepository.updateStatus(task.id(), "CANCELLED", "用户取消周计划发布");
        log.info("流程=周计划 步骤=用户取消周计划发布 userId={} taskId={} planId={}",
                userId, task.id(), task.weeklyPlanId());
        return new WeeklyWorkflowResult(true, "CANCEL", "CANCELLED", task.id(), task.weeklyPlanId(),
                null, null, null, null, false, 0, List.of(), List.of(), List.of(), null,
                "已取消周计划发布（任务编号 " + task.id() + "）");
    }

    @Transactional(readOnly = true)
    public WeeklyWorkflowResult status(String ilinkUserId, Long weeklyPlanId) {
        long userId;
        try {
            userId = userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (RuntimeException exception) {
            return WeeklyWorkflowResult.failure("STATUS", "USER_CONTEXT_REQUIRED", exception.getMessage(), List.of());
        }
        WeeklyPublishTaskRecord task = weeklyPlanId == null
                ? taskRepository.findLatest(userId).orElse(null)
                : taskRepository.findByPlanIdAndUserId(weeklyPlanId, userId).orElse(null);
        if (task == null) return WeeklyWorkflowResult.failure("STATUS", "WEEKLY_TASK_NOT_FOUND", "没有找到周计划任务", List.of());
        WeeklyPlanRecord plan = weeklyPlanRepository.findByIdAndUserId(task.weeklyPlanId(), userId).orElse(null);
        if (plan == null) {
            return resultFrom(null, task, null, null, List.of(), null, false);
        }
        // A weekly plan is persisted only after its grocery estimate has passed the
        // budget gate. The old status query discarded this fact and returned false,
        // leading the model to incorrectly tell users that their budget was short.
        BigDecimal target = null;
        BigDecimal budget = null;
        try {
            JSONObject strategy = JSONObject.parseObject(plan.contentStrategy());
            if (strategy != null) {
                target = strategy.getBigDecimal("targetDailyCalories");
                budget = strategy.getBigDecimal("budget");
            }
        } catch (Exception exception) {
            log.warn("流程=周计划 步骤=读取状态策略失败 planId={}", plan.id());
        }
        return resultFrom(plan, task, target, budget, List.of(), null, true);
    }

    void runPublishTask(String ilinkUserId, long taskId, String publishTime) {
        long userId = userResolver.requireDatabaseUserId(ilinkUserId);
        WeeklyPublishTaskRecord task = taskRepository.findByIdAndUserId(taskId, userId).orElse(null);
        if (task == null) return;
        try {
            notifyUser(ilinkUserId, taskId, "周计划后台任务已开始，接下来会按第1天到第7天依次生成文案、配图并提交小红书定时发布。" + System.lineSeparator() + "任务编号：" + taskId);
            LocalDate start = LocalDate.parse(weeklyPlanRepository
                    .findByIdAndUserId(task.weeklyPlanId(), userId)
                    .orElseThrow().planWeekStart());
            for (int day = 0; day < DAYS; day++) {
                if (isCancelled(taskId, userId)) {
                    notifyUser(ilinkUserId, taskId, "周计划发布已取消，已生成的内容保留为草稿，不再提交发布。");
                    log.info("流程=周计划 步骤=任务已取消，停止后台发布 taskId={}", taskId);
                    return;
                }
                String planDate = start.plusDays(day).toString();
                int dayNumber = day + 1;
                log.info("weekly publish daily content started day={} planDate={} taskId={}",
                        dayNumber, planDate, taskId);
                DailyContentResult content = dailyContentService.generateDailyContent(new GenerateContentRequest(
                        ilinkUserId, task.weeklyPlanId(), planDate, ContentCategory.DIARY,
                        "wechat_weekly_content_" + task.weeklyPlanId() + "_" + planDate));
                if (!content.success()) {
                    notifyUser(ilinkUserId, taskId, "第" + dayNumber + "天（" + planDate + "）笔记生成失败："
                            + safeDisplay(content.errorMessage(), content.errorCode()));
                    throw new IllegalStateException("daily content failed: " + content.errorCode());
                }
                DraftResult draft = dailyContentService.createDraftFromDailyContent(ilinkUserId, content.planId());
                if (!draft.success()) {
                    notifyUser(ilinkUserId, taskId, "第" + dayNumber + "天（" + planDate + "）草稿创建失败："
                            + safeDisplay(draft.errorMessage(), draft.errorCode()));
                    throw new IllegalStateException("draft creation failed: " + draft.errorCode());
                }
                draft = waitForMedia(ilinkUserId, draft);
                if (draft.mediaItems() == null || draft.mediaItems().isEmpty()) {
                    notifyUser(ilinkUserId, taskId, "第" + dayNumber + "天（" + planDate
                            + "）配图生成失败，暂未提交小红书，请查看日志后重试。");
                    throw new IllegalStateException("daily draft media not ready id=" + draft.draftId());
                }
                if (isCancelled(taskId, userId)) {
                    notifyUser(ilinkUserId, taskId, "周计划发布已取消，当天草稿保留为草稿，不再提交发布。");
                    log.info("流程=周计划 步骤=任务已取消，停止当天提交 taskId={} day={}", taskId, dayNumber);
                    return;
                }
                if ("PUBLISHED".equals(draft.status())) {
                    notifyUser(ilinkUserId, taskId, formatDailyCompletion(
                            dayNumber, planDate, publishTime, content, draft.mediaItems().size(), true));
                    log.info("流程=周计划 步骤=跳过已发布草稿 draftId={}", draft.draftId());
                    continue;
                }
                DraftResult submitted = publishDraftService.submitDraft(ilinkUserId, draft.draftId());
                if (!submitted.success()) {
                    notifyUser(ilinkUserId, taskId, "第" + dayNumber + "天（" + planDate + "）草稿校验失败："
                            + safeDisplay(submitted.errorMessage(), submitted.errorCode()));
                    throw new IllegalStateException("draft validation failed id=" + draft.draftId());
                }
                DraftResult approved = publishDraftService.approve(ilinkUserId, draft.draftId(),
                        new DraftApproveRequest(true, "用户已确认周计划自动发布"));
                if (!approved.success()) {
                    notifyUser(ilinkUserId, taskId, "第" + dayNumber + "天（" + planDate + "）草稿审核失败："
                            + safeDisplay(approved.errorMessage(), approved.errorCode()));
                    throw new IllegalStateException("draft approval failed id=" + draft.draftId());
                }
                String scheduleAt = scheduleAt(planDate, publishTime);
                var published = mcpPublishService.publish(ilinkUserId, draft.draftId(),
                        new XiaohongshuPublishOptions(null, false, scheduleAt, List.of()));
                if (!published.success()) {
                    notifyUser(ilinkUserId, taskId, "第" + dayNumber + "天（" + planDate + "）提交小红书失败："
                            + safeDisplay(published.errorMessage(), published.errorCode()));
                    throw new IllegalStateException("MCP publish failed: " + published.errorCode());
                }
                notifyUser(ilinkUserId, taskId, formatDailyCompletion(
                        dayNumber, planDate, publishTime, content, draft.mediaItems().size(), false));
            }
            taskRepository.updateStatus(taskId, "SCHEDULED", "");
            notifyUser(ilinkUserId, taskId, "七天笔记、配图和小红书定时任务都已完成，共 7 天，每天 " + publishTime + " 发布。");
            log.info("流程=周计划 步骤=七日定时发布完成 taskId={} planId={}", taskId, task.weeklyPlanId());
        } catch (Exception exception) {
            taskRepository.updateStatus(taskId, "FAILED", safeError(exception));
            notifyUser(ilinkUserId, taskId, "周计划后台发布中断，任务已标记为失败，请发送“重新生成一周计划”后再试。");
            log.error("流程=周计划 步骤=后台发布失败 taskId={} planId={}", taskId, task.weeklyPlanId(), exception);
        }
    }

    /** 后台循环检查：任务已被用户取消（或记录消失）时立即停止。 */
    private boolean isCancelled(long taskId, long userId) {
        return taskRepository.findByIdAndUserId(taskId, userId)
                .map(task -> "CANCELLED".equals(task.status()))
                .orElse(true);
    }

    /** Builds the single compact success notification emitted for one publishing day. */
    private String formatDailyCompletion(int dayNumber, String planDate, String publishTime,
            DailyContentResult content, int imageCount, boolean alreadyPublished) {
        String status = alreadyPublished ? "此前已提交，已跳过重复发布" : "已设置小红书定时发布";
        return "第" + dayNumber + "天（" + planDate + "）已完成："
                + "《" + safeDisplay(content.contentTitle(), "未命名") + "》，"
                + "配图" + imageCount + "张，"
                + status + "（" + planDate + " " + publishTime + "）。";
    }

    /** Queues the newest task state when the current iLink context can no longer reply. */
    private void notifyUser(String ilinkUserId, long taskId, String message) {
        if (!StringUtils.hasText(message)) return;
        try {
            notificationService.sendOrQueue(ilinkUserId, taskId, message);
        } catch (RuntimeException exception) {
            log.warn("流程=周计划 步骤=微信进度通知入队失败 taskId={} userHash={} exceptionType={}",
                    taskId, mask(ilinkUserId), exception.getClass().getSimpleName());
        }
    }

    private String safeDisplay(String value, String fallback) {
        return StringUtils.hasText(value) ? value : fallback;
    }

    private String mask(String value) {
        return value == null ? "unknown" : Integer.toHexString(value.hashCode());
    }

    private DraftResult waitForMedia(String ilinkUserId, DraftResult initial) throws InterruptedException {
        DraftResult current = initial;
        if (!current.success()) return current;
        for (int attempt = 0; attempt < 120; attempt++) {
            if (current.mediaItems() != null && !current.mediaItems().isEmpty()) return current;
            if ("FILL_FAILED".equals(current.status()) || "PUBLISH_FAILED".equals(current.status())) return current;
            Thread.sleep(5000);
            current = publishDraftService.getDraft(ilinkUserId, current.draftId());
        }
        return current;
    }

    private String scheduleAt(String date, String time) {
        LocalDateTime value = LocalDateTime.of(LocalDate.parse(date), LocalTime.parse(time));
        return value.atZone(ZoneId.of(TIMEZONE)).toOffsetDateTime().format(DATE_TIME_FORMAT);
    }

    private boolean publishWindowValid(long planId, long userId, String time) {
        try {
            LocalDate start = LocalDate.parse(weeklyPlanRepository.findByIdAndUserId(planId, userId)
                    .orElseThrow().planWeekStart());
            OffsetDateTime now = OffsetDateTime.now(ZoneId.of(TIMEZONE));
            for (int day = 0; day < DAYS; day++) {
                OffsetDateTime at = LocalDateTime.of(start.plusDays(day), LocalTime.parse(time))
                        .atZone(ZoneId.of(TIMEZONE)).toOffsetDateTime();
                long hours = ChronoUnit.MINUTES.between(now, at);
                if (hours < 60 || hours > 14L * 24L * 60L) return false;
            }
            return true;
        } catch (Exception exception) {
            return false;
        }
    }

    private OptionalPlan existingPlan(long userId, String uniqueKey) {
        WeeklyPlanRecord plan = weeklyPlanRepository.findByUniqueKey(userId, uniqueKey).orElse(null);
        if (plan == null) return new OptionalPlan(null, null);
        WeeklyPublishTaskRecord task = taskRepository.findByPlanIdAndUserId(plan.id(), userId).orElse(null);
        return new OptionalPlan(plan, task);
    }

    /** 参数指纹：人数/预算/口味/发布时间任一变化都会得到新计划键，同参数重复请求保持幂等复用。 */
    private String paramsFingerprint(Integer peopleCount, BigDecimal budget,
            String dietaryRestrictions, String publishTime) {
        StringBuilder raw = new StringBuilder();
        raw.append(peopleCount == null ? "" : peopleCount).append('|');
        raw.append(budget == null ? "" : budget.stripTrailingZeros().toPlainString()).append('|');
        raw.append(dietaryRestrictions == null ? "" : dietaryRestrictions.trim()).append('|');
        raw.append(publishTime == null ? "" : publishTime.trim());
        return Integer.toHexString(raw.toString().hashCode());
    }

    private WeeklyWorkflowResult resultFrom(WeeklyPlanRecord plan, WeeklyPublishTaskRecord task,
            BigDecimal target, BigDecimal budget, List<WeeklyDayPlan> generatedDays) {
        return resultFrom(plan, task, target, budget, generatedDays, null, true);
    }

    private WeeklyWorkflowResult resultFrom(WeeklyPlanRecord plan, WeeklyPublishTaskRecord task,
            BigDecimal target, BigDecimal budget, List<WeeklyDayPlan> generatedDays,
            BigDecimal estimatedTotal, boolean withinBudget) {
        if (plan == null || task == null) return WeeklyWorkflowResult.failure("STATUS", "WEEKLY_TASK_NOT_FOUND", "周计划不存在", List.of());
        List<WeeklyWorkflowResult.WeeklyDaySummary> days = generatedDays.isEmpty()
                ? summariesFromPlan(plan) : generatedDays.stream().map(day -> new WeeklyWorkflowResult.WeeklyDaySummary(
                        day.date().toString(), day.menu().stream().map(MenuItem::getName).toList(), day.calories())).toList();
        return new WeeklyWorkflowResult(true, "WEEKLY_PLAN", task.status(), task.id(), plan.id(),
                plan.planWeekStart(), target, estimatedTotal, budget, withinBudget, DAYS, days, List.of(), List.of(), null,
                task.status().equals("AWAITING_CONFIRMATION") ? "周计划已生成，等待用户确认" : null);
    }

    private List<PantryItem> pantry(long userId) {
        PantryResult stored = pantryService.listByDatabaseUserId(userId);
        if (!stored.success() || stored.items() == null) return List.of();
        return stored.items().stream().map(item -> {
            PantryItem result = new PantryItem();
            result.setName(item.name());
            result.setQuantity(item.quantity().stripTrailingZeros().toPlainString() + item.unit());
            return result;
        }).toList();
    }

    /** 把用户口述的“冰箱还有X”并入本次规划的可用食材，不落库；与已保存库存按名称去重。 */
    private void appendSpokenPantry(List<PantryItem> pantry, List<String> spokenPantryNames) {
        if (spokenPantryNames == null || spokenPantryNames.isEmpty()) {
            return;
        }
        Set<String> existing = pantry.stream()
                .map(PantryItem::getName)
                .filter(StringUtils::hasText)
                .collect(java.util.stream.Collectors.toSet());
        for (String raw : spokenPantryNames) {
            String name = raw == null ? "" : raw.trim();
            if (!StringUtils.hasText(name) || existing.contains(name)) {
                continue;
            }
            PantryItem item = new PantryItem();
            item.setName(name);
            item.setQuantity("1份");
            pantry.add(item);
            existing.add(name);
        }
    }

    private String dietJson(List<WeeklyDayPlan> days, BigDecimal target) {
        JSONObject root = new JSONObject();
        root.put("targetDailyCalories", target);
        JSONArray values = new JSONArray();
        for (WeeklyDayPlan day : days) {
            JSONObject item = new JSONObject();
            item.put("date", day.date().toString());
            item.put("calories", day.calories());
            item.put("nutrition", day.nutrition());
            JSONArray menu = new JSONArray();
            for (MenuItem dish : day.menu()) {
                JSONObject dishJson = new JSONObject();
                dishJson.put("name", dish.getName());
                dishJson.put("type", dish.getType());
                dishJson.put("ingredients", dish.getIngredients());
                menu.add(dishJson);
            }
            item.put("menu", menu);
            values.add(item);
        }
        root.put("days", values);
        return root.toJSONString();
    }

    private String topics(LocalDate start) {
        JSONArray values = new JSONArray();
        for (int i = 0; i < DAYS; i++) values.add("健康饮食记录 " + start.plusDays(i));
        return values.toJSONString();
    }

    private String strategyJson(BigDecimal target, BigDecimal budget, String publishTime,
            int peopleCount, String dietaryRestrictions) {
        JSONObject value = new JSONObject();
        value.put("source", "weekly_health_workflow");
        value.put("targetDailyCalories", target);
        value.put("budget", budget);
        value.put("publishTime", publishTime == null ? "" : publishTime);
        value.put("peopleCount", peopleCount);
        value.put("dietaryRestrictions", dietaryRestrictions == null ? "" : dietaryRestrictions);
        value.put("timezone", TIMEZONE);
        return value.toJSONString();
    }

    /** Restores the seven-day preview from SQLite when an idempotent request reuses a saved plan. */
    private List<WeeklyWorkflowResult.WeeklyDaySummary> summariesFromPlan(WeeklyPlanRecord plan) {
        try {
            JSONObject root = JSONObject.parseObject(plan.dietPlanJson());
            JSONArray storedDays = root == null ? null : root.getJSONArray("days");
            if (storedDays == null) return List.of();
            List<WeeklyWorkflowResult.WeeklyDaySummary> summaries = new ArrayList<>();
            for (Object value : storedDays) {
                JSONObject day = (JSONObject) value;
                JSONArray menu = day.getJSONArray("menu");
                List<String> dishes = new ArrayList<>();
                if (menu != null) {
                    for (Object dishValue : menu) {
                        String name = ((JSONObject) dishValue).getString("name");
                        if (StringUtils.hasText(name)) dishes.add(name);
                    }
                }
                summaries.add(new WeeklyWorkflowResult.WeeklyDaySummary(
                        day.getString("date"), dishes, day.getBigDecimal("calories")));
            }
            return List.copyOf(summaries);
        } catch (RuntimeException exception) {
            log.warn("流程=周计划 步骤=恢复菜单预览失败 planId={} exceptionType={}",
                    plan.id(), exception.getClass().getSimpleName());
            return List.of();
        }
    }

    private boolean validTime(String value) {
        try {
            LocalTime.parse(value, DateTimeFormatter.ofPattern("HH:mm"));
            return value != null && value.matches("(?:[01]\\d|2[0-3]):[0-5]\\d");
        } catch (Exception exception) {
            return false;
        }
    }

    private String safeError(Exception exception) {
        String value = exception.getMessage();
        return StringUtils.hasText(value) ? value.substring(0, Math.min(value.length(), 500)) : exception.getClass().getSimpleName();
    }

    private record OptionalPlan(WeeklyPlanRecord plan, WeeklyPublishTaskRecord task) {}
}
