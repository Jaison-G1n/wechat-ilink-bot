package com.example.ilinkbot.skill.impl;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.model.memory.UserMemory;
import com.example.ilinkbot.model.memory.UserMemoryScope;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.FieldType;
import com.example.ilinkbot.routing.MissingField;
import com.example.ilinkbot.service.memory.UserMemoryService;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.ConfirmableBusinessSkill;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.api.SkillInputSchemaProvider;
import com.example.ilinkbot.skill.api.SkillMetadata;
import com.example.ilinkbot.skill.api.SkillParameterCodec;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 显式用户偏好记忆：只有“记住/忘记/查看”等明确表达进入；写入与删除都需确认。 */
@Component
public class UserPreferenceMemorySkill implements
        ConfirmableBusinessSkill<UserPreferenceMemorySkill.MemoryParameters, Object>,
        SkillParameterCodec<UserPreferenceMemorySkill.MemoryParameters>,
        SkillInputSchemaProvider {

    public static final String CODE = "USER_PREFERENCE_MEMORY";
    private static final int VERSION = 1;

    private final UserMemoryService memoryService;

    public UserPreferenceMemorySkill(UserMemoryService memoryService) {
        this.memoryService = memoryService;
    }

    public record MemoryParameters(UserMemoryScope scope, String memoryKey, String value) {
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
        return new SkillMetadata(CODE, "用户偏好记忆", "用户明确要求保存/查看/删除的长期偏好",
                Map.of(
                        "LIST_MEMORIES", RiskLevel.READ,
                        "REMEMBER_PREFERENCE", RiskLevel.WRITE,
                        "UPDATE_PREFERENCE", RiskLevel.WRITE,
                        "FORGET_PREFERENCE", RiskLevel.WRITE));
    }

    @Override
    public SkillResult<Object> handle(RequestContext context, SkillSession session,
            MemoryParameters parameters) {
        return switch (session.actionCode()) {
            case "LIST_MEMORIES" -> listMemories(context, session);
            case "REMEMBER_PREFERENCE", "UPDATE_PREFERENCE" ->
                    prepareSave(context, session, parameters, false);
            case "FORGET_PREFERENCE" -> prepareForget(context, session, parameters);
            default -> SkillResult.failure(CODE, VERSION, session.actionCode(), "UNKNOWN_ACTION",
                    "未知操作：" + session.actionCode(), context.traceId());
        };
    }

    @Override
    public SkillResult<Object> executeConfirmed(RequestContext context, SkillSession session,
            MemoryParameters parameters) {
        if (parameters.scope() == null || !StringUtils.hasText(parameters.memoryKey())) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "INVALID_MEMORY",
                    "记忆内容无效", context.traceId());
        }
        if ("FORGET_PREFERENCE".equals(session.actionCode())) {
            memoryService.forget(context.resolvedDatabaseUserId(), parameters.scope(), parameters.memoryKey());
            return SkillResult.success(CODE, VERSION, session.actionCode(), Map.of("memoryKey",
                    parameters.memoryKey()), "已忘记这条偏好。", context.traceId());
        }
        UserMemory saved = memoryService.save(context.resolvedDatabaseUserId(), parameters.scope(),
                parameters.memoryKey(), parameters.value(), parameters.value());
        return SkillResult.success(CODE, VERSION, session.actionCode(), saved,
                "已记住：" + parameters.scope() + " / " + parameters.memoryKey() + "。", context.traceId());
    }

    @Override
    public MemoryParameters fromParameters(Map<String, Object> parameters) {
        Map<String, Object> source = parameters == null ? Map.of() : parameters;
        String text = source.get("userText") == null ? "" : source.get("userText").toString();
        UserMemoryScope scope = scope(source.get("scope"));
        String key = string(source.get("memoryKey"));
        String value = string(source.get("value"));
        if (scope == null || !StringUtils.hasText(key)) {
            String phrase = extractPhrase(text);
            if (!StringUtils.hasText(phrase)) {
                return new MemoryParameters(null, null, null);
            }
            scope = scopeOf(phrase);
            key = phrase;
            value = phrase;
        }
        return new MemoryParameters(scope, key, value);
    }

    @Override
    public List<ExpectedInputSchema> expectedInputs(String actionCode) {
        if ("FORGET_PREFERENCE".equals(actionCode) || "REMEMBER_PREFERENCE".equals(actionCode)
                || "UPDATE_PREFERENCE".equals(actionCode)) {
            return List.of(new ExpectedInputSchema("preferenceText", FieldType.FREE_TEXT, true,
                    null, null, List.of(), "你想记住/忘记什么偏好？例如：我不吃辣。"));
        }
        return List.of();
    }

    private SkillResult<Object> listMemories(RequestContext context, SkillSession session) {
        List<UserMemory> memories = memoryService.listActive(context.resolvedDatabaseUserId(), 50);
        if (memories.isEmpty()) {
            return SkillResult.success(CODE, VERSION, session.actionCode(), List.of(),
                    "目前没有保存任何偏好记忆。", context.traceId());
        }
        String lines = memories.stream()
                .map(memory -> "- " + memory.scope() + "：" + memory.memoryKey())
                .reduce((left, right) -> left + "\n" + right).orElse("");
        return SkillResult.success(CODE, VERSION, session.actionCode(), memories,
                "我记住的偏好：\n" + lines, context.traceId());
    }

    private SkillResult<Object> prepareSave(RequestContext context, SkillSession session,
            MemoryParameters parameters, boolean force) {
        if (parameters.scope() == null || !StringUtils.hasText(parameters.memoryKey())) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("preferenceText", "缺少偏好内容")),
                    "你想记住什么偏好？例如：记住我不吃辣。", context.traceId());
        }
        ActionPreview preview = new ActionPreview(session.actionCode(),
                "将保存偏好：" + parameters.scope() + " / " + parameters.memoryKey(),
                Map.of(), Map.of("scope", parameters.scope().name(), "memoryKey", parameters.memoryKey()));
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(), preview, null,
                "将保存偏好：" + parameters.scope() + " / " + parameters.memoryKey()
                        + "。请明确回复“确认记住”。", context.traceId());
    }

    private SkillResult<Object> prepareForget(RequestContext context, SkillSession session,
            MemoryParameters parameters) {
        if (parameters.scope() == null || !StringUtils.hasText(parameters.memoryKey())) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("preferenceText", "缺少要忘记的内容")),
                    "你想忘记哪条偏好？例如：忘掉我不吃辣。", context.traceId());
        }
        Optional<UserMemory> existing = memoryService.findActiveByKey(
                context.resolvedDatabaseUserId(), parameters.scope(), parameters.memoryKey());
        if (existing.isEmpty()) {
            return SkillResult.success(CODE, VERSION, session.actionCode(), Map.of(),
                    "没有找到这条偏好：" + parameters.memoryKey() + "。", context.traceId());
        }
        ActionPreview preview = new ActionPreview(session.actionCode(),
                "将删除偏好：" + existing.get().scope() + " / " + existing.get().memoryKey(),
                Map.of("memoryKey", existing.get().memoryKey()), Map.of());
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(), preview, null,
                "将删除偏好：" + existing.get().memoryKey() + "。删除后不再影响后续内容。请明确回复“确认忘记”。",
                context.traceId());
    }

    private String extractPhrase(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
                "^(?:帮我记住|记住|以后都|我的偏好是|忘掉|忘记|帮我忘掉)\\s*(.+)$").matcher(text.trim());
        if (!matcher.matches()) {
            return "";
        }
        return matcher.group(1).replaceAll("[。！!？?\\s]+$", "");
    }

    private UserMemoryScope scopeOf(String phrase) {
        if (phrase == null) {
            return UserMemoryScope.GENERAL_PREFERENCE;
        }
        if (containsAny(phrase, "不吃辣", "忌口", "辣", "香菜", "饮食")) {
            return UserMemoryScope.FOOD_PREFERENCE;
        }
        if (containsAny(phrase, "训练", "锻炼", "运动", "跑步", "健身")) {
            return UserMemoryScope.TRAINING_PREFERENCE;
        }
        if (containsAny(phrase, "文案", "语气", "风格", "轻松", "正式", "小红书")) {
            return UserMemoryScope.CONTENT_STYLE;
        }
        if (containsAny(phrase, "预算", "花费", "钱")) {
            return UserMemoryScope.BUDGET_PREFERENCE;
        }
        return UserMemoryScope.GENERAL_PREFERENCE;
    }

    private UserMemoryScope scope(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return UserMemoryScope.valueOf(value.toString().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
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
