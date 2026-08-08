package com.example.ilinkbot.skill.impl;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.model.weekly.WeeklyWorkflowResult;
import com.example.ilinkbot.model.weekly.WeeklyWorkflowResult.WeeklyDaySummary;
import com.example.ilinkbot.routing.ExpectedInputMatcher;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.FieldType;
import com.example.ilinkbot.routing.MissingField;
import com.example.ilinkbot.service.weekly.WeeklyHealthPublishingService;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.CancellableBusinessSkill;
import com.example.ilinkbot.skill.api.ConfirmableBusinessSkill;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.api.SkillInputSchemaProvider;
import com.example.ilinkbot.skill.api.SkillMetadata;
import com.example.ilinkbot.skill.api.SkillParameterCodec;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 周计划发布：生成七天菜单预览，明确确认后由服务后台生成内容并定时发布到小红书；支持调整与状态查询。 */
@Component
public class WeeklyPublishSkill implements
        ConfirmableBusinessSkill<WeeklyPublishSkill.WeeklyParameters, Object>,
        CancellableBusinessSkill<WeeklyPublishSkill.WeeklyParameters, Object>,
        SkillParameterCodec<WeeklyPublishSkill.WeeklyParameters>,
        SkillInputSchemaProvider {

    public static final String CODE = "WEEKLY_PUBLISH";
    public static final String ACTION_PREPARE = "PREPARE_WEEKLY_PLAN";
    public static final String ACTION_ADJUST = "ADJUST_WEEKLY_PLAN";
    public static final String ACTION_STATUS = "VIEW_WEEKLY_STATUS";
    public static final String ACTION_CONFIRM = "CONFIRM_WEEKLY_PUBLISH";
    public static final String ACTION_CANCEL = "CANCEL_WEEKLY_PUBLISH";
    private static final int VERSION = 1;

    private static final Pattern PEOPLE = Pattern.compile("(\\d+|[一二两三四五六七八九十]+)\\s*(?:个)?人");
    private static final Pattern BUDGET = Pattern.compile("预算\\s*(\\d+(?:\\.\\d+)?)\\s*(?:元|块)?");
    private static final Pattern WEEK_START = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern PUBLISH_TIME = Pattern.compile("(\\d{1,2}[:：]\\d{2})");
    private static final Pattern SPOKEN_PANTRY = Pattern.compile(
            "(?:冰箱|冰柜|家里|厨房)(?:里|中)?(?:还有|有|剩|只剩|只有|剩下)([^，。；\\s]+(?:、[^，。；\\s]+)*)");
    private static final Pattern DIET_PREFERENCES = Pattern.compile(
            "不喜欢?吃[^，。；\\s、]{1,12}"
                    + "|喜欢?吃辣"
                    + "|不吃[^，。；\\s、]{1,12}"
                    + "|(?:海鲜|牛羊肉|牛肉|羊肉|肉)[^，。；\\s、]{1,12}"
                    + "|每天不一样");

    private final WeeklyHealthPublishingService publishingService;

    public WeeklyPublishSkill(WeeklyHealthPublishingService publishingService) {
        this.publishingService = publishingService;
    }

    public record WeeklyParameters(
            Integer peopleCount,
            BigDecimal budget,
            String dietaryRestrictions,
            String weekStart,
            String publishTime,
            Boolean forceRegenerate,
            Long weeklyPlanId,
            String adjustmentRequest
    ) {
    }

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public int version() {
        return VERSION;
    }

    @Override
    public SkillMetadata metadata() {
        return new SkillMetadata(CODE, "周计划发布", "生成七天菜单预览，确认后定时发布到小红书；支持调整与状态查询",
                Map.of(
                        ACTION_PREPARE, RiskLevel.GENERATE,
                        ACTION_ADJUST, RiskLevel.GENERATE,
                        ACTION_STATUS, RiskLevel.READ,
                        ACTION_CONFIRM, RiskLevel.WRITE,
                        ACTION_CANCEL, RiskLevel.WRITE));
    }

    @Override
    public SkillResult<Object> handle(RequestContext context, SkillSession session,
            WeeklyParameters parameters) {
        return switch (session.actionCode()) {
            case ACTION_PREPARE -> prepare(context, session, parameters);
            case ACTION_ADJUST -> adjust(context, session, parameters);
            case ACTION_STATUS -> status(context, session, parameters);
            case ACTION_CONFIRM -> prepareConfirm(context, session, parameters);
            case ACTION_CANCEL -> cancel(context, session, parameters);
            default -> SkillResult.failure(CODE, VERSION, session.actionCode(), "UNKNOWN_ACTION",
                    "未知操作：" + session.actionCode(), context.traceId());
        };
    }

    @Override
    public SkillResult<Object> executeConfirmed(RequestContext context, SkillSession session,
            WeeklyParameters parameters) {
        return confirm(context, session, parameters);
    }

    @Override
    public WeeklyParameters fromParameters(Map<String, Object> parameters) {
        Map<String, Object> source = parameters == null ? Map.of() : parameters;
        String text = source.get("userText") == null ? "" : source.get("userText").toString();
        Integer people = intValue(source.get("peopleCount"));
        if (people == null) {
            Matcher matcher = PEOPLE.matcher(text);
            if (matcher.find()) {
                people = matcher.group(1).matches("\\d+")
                        ? Integer.valueOf(matcher.group(1))
                        : ExpectedInputMatcher.chineseNumber(matcher.group(1));
            }
        }
        BigDecimal budget = decimal(source.get("budget"));
        if (budget == null) {
            Matcher matcher = BUDGET.matcher(text);
            if (matcher.find()) {
                budget = new BigDecimal(matcher.group(1));
            }
        }
        String weekStart = string(source.get("weekStart"));
        if (weekStart == null) {
            Matcher matcher = WEEK_START.matcher(text);
            if (matcher.find()) {
                weekStart = matcher.group(1);
            }
        }
        String publishTime = string(source.get("publishTime"));
        if (publishTime == null) {
            Matcher matcher = PUBLISH_TIME.matcher(text);
            if (matcher.find()) {
                publishTime = matcher.group(1).replace('：', ':');
            }
        }
        String dietary = string(source.get("dietaryRestrictions"));
        if (dietary == null) {
            Matcher matcher = DIET_PREFERENCES.matcher(text);
            StringBuilder collected = new StringBuilder();
            while (matcher.find()) {
                String clause = matcher.group().trim();
                if (!clause.isEmpty() && collected.indexOf(clause) < 0) {
                    if (collected.length() > 0) {
                        collected.append("，");
                    }
                    collected.append(clause);
                }
            }
            dietary = collected.length() > 0 ? collected.toString() : null;
        }
        Boolean force = booleanValue(source.get("forceRegenerate"));
        if (force == null) {
            force = containsAny(text, "重新生成", "重新安排", "重来", "换一版", "重新发布");
        }
        Long weeklyPlanId = longValue(source.get("weeklyPlanId"));
        String adjustment = string(source.get("adjustmentRequest"));
        return new WeeklyParameters(people, budget, dietary, weekStart, publishTime, force,
                weeklyPlanId, adjustment);
    }

    @Override
    public List<ExpectedInputSchema> expectedInputs(String actionCode) {
        if (ACTION_PREPARE.equals(actionCode)) {
            return List.of(
                    new ExpectedInputSchema("peopleCount", FieldType.INTEGER, true, null, null,
                            List.of(), "几个人吃饭？"),
                    new ExpectedInputSchema("budget", FieldType.MONEY, true, "CNY", null,
                            List.of(), "一周采购预算多少？"),
                    new ExpectedInputSchema("weekStart", FieldType.DATE, true, null, null,
                            List.of(), "周一日期是什么？例如：2026-08-03。"),
                    new ExpectedInputSchema("publishTime", FieldType.TIME, false, null, null,
                            List.of(), "每天几点发布？例如：20:00。"));
        }
        if (ACTION_ADJUST.equals(actionCode)) {
            return List.of(new ExpectedInputSchema("adjustmentRequest", FieldType.FREE_TEXT, true,
                    null, null, List.of(), "你想怎么调整？例如：周三改成鸡胸肉。"));
        }
        return List.of();
    }

    private SkillResult<Object> prepare(RequestContext context, SkillSession session,
            WeeklyParameters parameters) {
        WeeklyWorkflowResult result = publishingService.prepare(
                context.userId(),
                parameters.peopleCount(),
                parameters.budget(),
                parameters.dietaryRestrictions(),
                parameters.weekStart(),
                parameters.publishTime(),
                Boolean.TRUE.equals(parameters.forceRegenerate()),
                spokenPantryFrom(session));
        return afterPrepare(context, session, result);
    }

    /** 解析用户原话里的“冰箱还有鸡胸肉、西兰花”，只参与本次规划，不写入库存。 */
    private List<String> spokenPantryFrom(SkillSession session) {
        Object userText = session == null || session.collectedParameters() == null
                ? null : session.collectedParameters().get("userText");
        if (userText == null) {
            return List.of();
        }
        Matcher matcher = SPOKEN_PANTRY.matcher(userText.toString());
        if (!matcher.find()) {
            return List.of();
        }
        return java.util.Arrays.stream(matcher.group(1).split("[、，,]"))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .toList();
    }

    private SkillResult<Object> adjust(RequestContext context, SkillSession session,
            WeeklyParameters parameters) {
        if (!StringUtils.hasText(parameters.adjustmentRequest())) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("adjustmentRequest", "缺少调整要求")),
                    "请告诉我具体要调整什么，例如：周三改成鸡胸肉。", context.traceId());
        }
        WeeklyWorkflowResult result = publishingService.adjust(context.userId(),
                parameters.weeklyPlanId(), parameters.adjustmentRequest().trim());
        return afterPrepare(context, session, result);
    }

    /** prepare/adjust 成功都进入等待确认，确认后由 executeConfirmed 触发发布。 */
    private SkillResult<Object> afterPrepare(RequestContext context, SkillSession session,
            WeeklyWorkflowResult result) {
        if (result == null || !result.success()) {
            if (result != null && "MISSING_REQUIRED_FIELDS".equals(result.errorCode())) {
                return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                        List.of(new MissingField("weeklyPlanFields", "缺少人数、预算或周一日期")),
                        "请补充人数、预算和周一日期（YYYY-MM-DD），例如：3个人，预算700，从2026-08-03开始。",
                        context.traceId());
            }
            return SkillResult.failure(CODE, VERSION, session.actionCode(),
                    StringUtils.hasText(result.errorMessage()) ? result.errorMessage() : "周计划准备失败",
                    result == null ? "WEEKLY_PREPARE_FAILED" : result.errorCode(),
                    result == null ? "周计划准备失败" : result.errorMessage(),
                    context.traceId());
        }
        Map<String, Object> after = Map.of(
                "weeklyPlanId", result.weeklyPlanId(),
                "taskId", result.taskId());
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(),
                new ActionPreview(ACTION_CONFIRM, "将确认周计划七天菜单并定时发布到小红书", Map.of(), after),
                null, previewMessage(result), context.traceId());
    }

    private SkillResult<Object> status(RequestContext context, SkillSession session,
            WeeklyParameters parameters) {
        WeeklyWorkflowResult result = publishingService.status(context.userId(), parameters.weeklyPlanId());
        if (result == null || !result.success()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(),
                    result == null ? "WEEKLY_STATUS_FAILED" : result.errorCode(),
                    result == null ? "周计划状态查询失败" : result.errorMessage(), context.traceId());
        }
        return SkillResult.success(CODE, VERSION, session.actionCode(), result,
                "周计划发布状态：" + result.status()
                        + (StringUtils.hasText(result.errorMessage()) ? "，" + result.errorMessage() : ""),
                context.traceId());
    }

    private SkillResult<Object> prepareConfirm(RequestContext context, SkillSession session,
                                               WeeklyParameters parameters) {
        Long weeklyPlanId = resolveWeeklyPlanId(parameters, session);
        if (weeklyPlanId == null) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "WEEKLY_PLAN_ID_MISSING",
                    "缺少周计划编号，请先生成周计划菜单", context.traceId());
        }
        Long taskId = resolveTaskId(context, weeklyPlanId, session);
        if (taskId == null) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "WEEKLY_TASK_ID_MISSING",
                    "未找到周计划任务，请先生成周计划菜单", context.traceId());
        }
        Map<String, Object> identity = Map.of(
                "weeklyPlanId", weeklyPlanId,
                "taskId", taskId);
        ActionPreview preview = new ActionPreview(ACTION_CONFIRM, "将确认周计划七天菜单并定时发布到小红书",
                identity, identity);
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(), preview, null,
                "将确认周计划（编号 " + weeklyPlanId + "）并定时发布到小红书。请明确回复“确认发布”。",
                context.traceId());
    }

    private SkillResult<Object> confirm(RequestContext context, SkillSession session,
            WeeklyParameters parameters) {
        Long weeklyPlanId = resolveWeeklyPlanId(parameters, session);
        if (weeklyPlanId == null) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "WEEKLY_PLAN_ID_MISSING",
                    "缺少周计划编号，请先生成周计划菜单", context.traceId());
        }
        WeeklyWorkflowResult result = publishingService.confirm(context.userId(), weeklyPlanId,
                true, parameters.publishTime());
        if (result == null || !result.success()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(),
                    result == null ? "周计划发布失败" : result.errorMessage(),
                    result == null ? "WEEKLY_PUBLISH_FAILED" : result.errorCode(),
                    result == null ? "周计划发布失败" : result.errorMessage(),
                    context.traceId());
        }
        return SkillResult.success(CODE, VERSION, session.actionCode(), result,
                StringUtils.hasText(result.errorMessage()) ? result.errorMessage() : "周计划已确认发布。",
                context.traceId());
    }

    @Override
    public SkillResult<Object> cancel(RequestContext context, SkillSession session,
            WeeklyParameters parameters) {
        Long weeklyPlanId = resolveWeeklyPlanId(parameters, session);
        WeeklyWorkflowResult result = publishingService.cancel(context.userId(), weeklyPlanId);
        if (result == null || !result.success()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(),
                    result == null ? "WEEKLY_CANCEL_FAILED" : result.errorCode(),
                    result == null ? "周计划取消失败" : result.errorMessage(), context.traceId());
        }
        return SkillResult.success(CODE, VERSION, session.actionCode(), result,
                StringUtils.hasText(result.errorMessage()) ? result.errorMessage() : "周计划发布已取消。",
                context.traceId());
    }

    private Long resolveWeeklyPlanId(WeeklyParameters parameters, SkillSession session) {
        if (parameters.weeklyPlanId() != null) {
            return parameters.weeklyPlanId();
        }
        if (session.previewData() != null) {
            Object value = session.previewData().get("weeklyPlanId");
            if (value instanceof Number number) {
                return number.longValue();
            }
        }
        return null;
    }

    private Long resolveTaskId(RequestContext context, Long weeklyPlanId, SkillSession session) {
        if (session.previewData() != null) {
            Object value = session.previewData().get("taskId");
            if (value instanceof Number number) {
                return number.longValue();
            }
        }
        WeeklyWorkflowResult status = publishingService.status(context.userId(), weeklyPlanId);
        return status == null || !status.success() ? null : status.taskId();
    }

    private String previewMessage(WeeklyWorkflowResult result) {
        StringBuilder message = new StringBuilder("七天菜单已生成（状态：" + result.status() + "）\n");
        if (result.days() != null && !result.days().isEmpty()) {
            for (WeeklyDaySummary day : result.days()) {
                message.append("- ").append(day.date()).append("：");
                if (day.dishes() == null || day.dishes().isEmpty()) {
                    message.append("待生成");
                } else {
                    message.append(String.join("、", day.dishes()));
                }
                if (day.calories() != null) {
                    message.append("（约 ").append(day.calories().stripTrailingZeros().toPlainString())
                            .append(" kcal）");
                }
                message.append("\n");
            }
        } else {
            message.append("（菜单详情后台生成中）\n");
        }
        if (result.budget() != null) {
            message.append("预算 ").append(result.budget().stripTrailingZeros().toPlainString()).append(" 元")
                    .append(result.withinBudget() ? "（预算内）" : "（超出预算）").append("\n");
        }
        message.append("确认后将在每天指定时间发布到小红书。请回复“确认发布”。");
        return message.toString();
    }

    private BigDecimal decimal(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private Integer intValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.valueOf(value.toString());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private Long longValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && text.matches("\\d+")) {
            return Long.parseLong(text);
        }
        return null;
    }

    private Boolean booleanValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean flag) {
            return flag;
        }
        return Boolean.valueOf(value.toString());
    }

    private String string(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return StringUtils.hasText(text) ? text : null;
    }

    private boolean containsAny(String text, String... values) {
        for (String value : values) {
            if (text.contains(value)) {
                return true;
            }
        }
        return false;
    }
}
