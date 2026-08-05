package com.example.ilinkbot.tools.blogger;

import com.example.ilinkbot.model.weekly.WeeklyWorkflowResult;
import com.example.ilinkbot.service.chat.AgentChatService;
import com.example.ilinkbot.service.weekly.WeeklyHealthPublishingService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/** 暴露周菜单准备、调整、确认发布和进度查询四个 Function Calling 工具。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeeklyHealthPublishingTool {

    private static final Pattern PEOPLE_PATTERN = Pattern.compile("(?<!\\d)(\\d+)\\s*(?:个)?人");
    private static final Pattern BUDGET_PATTERN = Pattern.compile("预算\\s*(\\d+(?:\\.\\d+)?)\\s*(?:元|块)?");
    private static final Pattern DATE_PATTERN = Pattern.compile("(20\\d{2})[-年/](\\d{1,2})[-月/](\\d{1,2})(?:日)?");
    private static final Pattern TIME_PATTERN = Pattern.compile("(?:每天|每日|晚上|晚间)?\\s*([01]?\\d|2[0-3])[:：]([0-5]\\d)");

    public static final String PREPARE_NAME = "prepare_weekly_health_plan";
    public static final String ADJUST_NAME = "adjust_weekly_health_plan";
    public static final String CONFIRM_NAME = "confirm_weekly_health_publish";
    public static final String STATUS_NAME = "get_weekly_health_publish_status";

    private final WeeklyHealthPublishingService service;

    @Tool(name = PREPARE_NAME, description = "生成并保存完整七天菜单预览，始终停留在等待确认状态。即使用户原话包含发布、定时或小红书，也不能直接发布；必须先向用户展示七天菜单，后续只有明确确认时才能调用 confirm_weekly_health_publish。本流程不调用晚餐、营养、采购或能量工具。")
    public WeeklyWorkflowResult prepareWeeklyHealthPlan(
            @ToolParam(description = "用餐人数，必须是正整数") Integer peopleCount,
            @ToolParam(description = "一周采购预算，单位人民币") BigDecimal budget,
            @ToolParam(required = false, description = "饮食限制，例如不吃辣、过敏原") String dietaryRestrictions,
            @ToolParam(description = "周一日期，格式 YYYY-MM-DD") String weekStart,
            @ToolParam(required = false, description = "每天小红书发布时间，格式 HH:mm；不发布时可省略") String publishTime,
            @ToolParam(required = false, description = "仅当用户明确要求重新生成、替换已有同一周计划时为 true；会创建新计划，不会复用旧计划") Boolean forceRegenerate,
            ToolContext context) {
        try {
            WeeklyRequestFallback fallback = fallbackFromCurrentMessage(context);
            Integer resolvedPeopleCount = peopleCount == null ? fallback.peopleCount() : peopleCount;
            BigDecimal resolvedBudget = budget == null ? fallback.budget() : budget;
            String resolvedWeekStart = weekStart == null || weekStart.isBlank() ? fallback.weekStart() : weekStart;
            String resolvedRestrictions = dietaryRestrictions == null || dietaryRestrictions.isBlank()
                    ? fallback.dietaryRestrictions() : dietaryRestrictions;
            String resolvedPublishTime = publishTime == null || publishTime.isBlank()
                    ? fallback.publishTime() : publishTime;
            boolean resolvedForceRegenerate = Boolean.TRUE.equals(forceRegenerate) || fallback.forceRegenerate();
            log.info("流程=周计划 步骤=工具参数已解析 人数={} 有预算={} 有周一日期={} 有发布时间={} 强制重新生成={}",
                    resolvedPeopleCount, resolvedBudget != null, resolvedWeekStart != null, resolvedPublishTime != null,
                    resolvedForceRegenerate);
            return service.prepare(userId(context), resolvedPeopleCount, resolvedBudget, resolvedRestrictions,
                    resolvedWeekStart, resolvedPublishTime, resolvedForceRegenerate);
        } catch (RuntimeException exception) {
            log.warn("周计划工具准备失败 exceptionType={}", exception.getClass().getSimpleName());
            return WeeklyWorkflowResult.failure("PREPARE", "WEEKLY_WORKFLOW_ERROR", "周计划准备失败", java.util.List.of());
        }
    }

    @Tool(name = CONFIRM_NAME, description = "只有用户明确说确认、同意发布后才能调用。确认后后台生成七篇每日小红书内容，等待图片素材完成，自动审批并通过 xiaohongshu-mcp 按每天指定时间定时发布；用户取消时 confirmed=false。")
    public WeeklyWorkflowResult confirmWeeklyHealthPublish(
            @ToolParam(required = false, description = "准备结果中的 weeklyPlanId；省略时使用当前用户最近一条待确认计划") Long weeklyPlanId,
            @ToolParam(description = "用户是否明确确认发布") Boolean confirmed,
            @ToolParam(required = false, description = "每天发布时间，格式 HH:mm；可以覆盖准备阶段的时间") String publishTime,
            ToolContext context) {
        try {
            return service.confirm(userId(context), weeklyPlanId, confirmed, publishTime);
        } catch (RuntimeException exception) {
            log.warn("周计划工具确认失败 exceptionType={}", exception.getClass().getSimpleName());
            return WeeklyWorkflowResult.failure("CONFIRM", "WEEKLY_WORKFLOW_ERROR", "周计划确认失败", java.util.List.of());
        }
    }

    @Tool(name = STATUS_NAME, description = "查询当前用户周计划发布任务的状态、计划编号和每日草稿进度；不执行任何发布操作。")
    public WeeklyWorkflowResult getWeeklyHealthPublishStatus(
            @ToolParam(required = false, description = "weeklyPlanId；省略时查询最近一条任务") Long weeklyPlanId,
            ToolContext context) {
        try {
            return service.status(userId(context), weeklyPlanId);
        } catch (RuntimeException exception) {
            log.warn("周计划工具查询失败 exceptionType={}", exception.getClass().getSimpleName());
            return WeeklyWorkflowResult.failure("STATUS", "WEEKLY_WORKFLOW_ERROR", "周计划状态查询失败", java.util.List.of());
        }
    }

    private String userId(ToolContext context) {
        // 仅从受信 ToolContext 读取用户，不允许模型传入 userId。
        Object value = context == null || context.getContext() == null
                ? null : context.getContext().get("userId");
        return value == null ? null : value.toString();
    }

    @Tool(name = ADJUST_NAME, description = "调整最近一条尚未确认发布的七天菜单。必须传入用户本轮明确提出的修改要求，例如‘周三改成鸡胸肉’；工具会复用原人数、预算、日期和发布时间，生成新的菜单预览，仍然不会发布。")
    public WeeklyWorkflowResult adjustWeeklyHealthPlan(
            @ToolParam(required = false, description = "要调整的 weeklyPlanId；省略时使用最近一条待确认计划") Long weeklyPlanId,
            @ToolParam(description = "用户明确提出的菜单修改要求，不得自行补充") String adjustmentRequest,
            ToolContext context) {
        try {
            return service.adjust(userId(context), weeklyPlanId, adjustmentRequest);
        } catch (RuntimeException exception) {
            log.warn("周计划工具调整失败 exceptionType={}", exception.getClass().getSimpleName());
            return WeeklyWorkflowResult.failure("ADJUST", "WEEKLY_WORKFLOW_ERROR", "周计划调整失败", java.util.List.of());
        }
    }

    /**
     * 模型偶尔会决定调用工具却遗漏用户已明确写出的字段。这里只补齐本轮原话中的确定值，
     * 未出现的字段仍保持为空，由服务返回缺失字段并追问，避免猜测。
     */
    private WeeklyRequestFallback fallbackFromCurrentMessage(ToolContext context) {
        Object value = context == null || context.getContext() == null
                ? null : context.getContext().get(AgentChatService.CURRENT_MESSAGE_CONTEXT_KEY);
        String text = value == null ? "" : value.toString();
        return new WeeklyRequestFallback(
                findInteger(PEOPLE_PATTERN, text),
                findDecimal(BUDGET_PATTERN, text),
                findDate(text),
                findRestriction(text),
                findTime(text),
                text.contains("重新生成一周计划") || text.contains("换一周菜单") || text.contains("重新安排同一周"));
    }

    private Integer findInteger(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private BigDecimal findDecimal(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? new BigDecimal(matcher.group(1)) : null;
    }

    private String findDate(String text) {
        Matcher matcher = DATE_PATTERN.matcher(text);
        if (!matcher.find()) return null;
        try {
            return LocalDate.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
                    Integer.parseInt(matcher.group(3))).format(DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (DateTimeParseException | NumberFormatException exception) {
            return null;
        }
    }

    private String findTime(String text) {
        Matcher matcher = TIME_PATTERN.matcher(text);
        return matcher.find() ? String.format("%02d:%s", Integer.parseInt(matcher.group(1)), matcher.group(2)) : null;
    }

    private String findRestriction(String text) {
        return text.contains("不吃辣") ? "不吃辣" : null;
    }

    private record WeeklyRequestFallback(Integer peopleCount, BigDecimal budget, String weekStart,
            String dietaryRestrictions, String publishTime, boolean forceRegenerate) {
    }
}
