package com.example.ilinkbot.tools.blogger;

import com.example.ilinkbot.model.weekly.WeeklyWorkflowResult;
import com.example.ilinkbot.service.weekly.WeeklyHealthPublishingService;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/** 暴露周菜单准备、确认发布和进度查询三个 Function Calling 工具。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeeklyHealthPublishingTool {

    public static final String PREPARE_NAME = "prepare_weekly_health_plan";
    public static final String CONFIRM_NAME = "confirm_weekly_health_publish";
    public static final String STATUS_NAME = "get_weekly_health_publish_status";

    private final WeeklyHealthPublishingService service;

    @Tool(name = PREPARE_NAME, description = "从当前用户 Pantry 库存和健康档案生成七天带克数菜单，循环计算采购清单和预算；只保存待确认计划，不生成草稿、不发布小红书。缺少参数时必须返回缺失字段并追问，不要猜测。")
    public WeeklyWorkflowResult prepareWeeklyHealthPlan(
            @ToolParam(description = "用餐人数，必须是正整数") Integer peopleCount,
            @ToolParam(description = "一周采购预算，单位人民币") BigDecimal budget,
            @ToolParam(required = false, description = "饮食限制，例如不吃辣、过敏原") String dietaryRestrictions,
            @ToolParam(description = "周一日期，格式 YYYY-MM-DD") String weekStart,
            @ToolParam(required = false, description = "每天小红书发布时间，格式 HH:mm；不发布时可省略") String publishTime,
            ToolContext context) {
        try {
            return service.prepare(userId(context), peopleCount, budget, dietaryRestrictions, weekStart, publishTime);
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
}
