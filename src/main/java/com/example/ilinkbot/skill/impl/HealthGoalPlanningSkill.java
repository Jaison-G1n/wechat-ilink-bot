package com.example.ilinkbot.skill.impl;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.FieldType;
import com.example.ilinkbot.routing.MissingField;
import com.example.ilinkbot.service.energy.HealthEnergyCalculator;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.BusinessSkill;
import com.example.ilinkbot.skill.api.ConfirmableBusinessSkill;
import com.example.ilinkbot.skill.api.SkillMetadata;
import com.example.ilinkbot.skill.api.SkillParameterCodec;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.api.SkillInputSchemaProvider;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 健康目标规划：查看/更新档案、计算目标热量、设置目标。目标热量不等于实际摄入。 */
@Component
public class HealthGoalPlanningSkill implements
        ConfirmableBusinessSkill<HealthGoalPlanningSkill.HealthGoalParameters, Object>,
        SkillParameterCodec<HealthGoalPlanningSkill.HealthGoalParameters>,
        SkillInputSchemaProvider {

    public static final String CODE = "HEALTH_GOAL_PLANNING";
    private static final int VERSION = 1;

    private static final Pattern WEIGHT = Pattern.compile("体重\\s*(\\d+(?:\\.\\d+)?)\\s*(kg|公斤|千克)?");
    private static final Pattern HEIGHT = Pattern.compile("身高\\s*(\\d+(?:\\.\\d+)?)\\s*(cm|厘米)?");
    private static final Pattern AGE = Pattern.compile("(?:年龄\\s*)?(\\d+)\\s*岁");

    private final UserHealthProfileService profileService;
    private final HealthEnergyCalculator calculator;

    public HealthGoalPlanningSkill(UserHealthProfileService profileService, HealthEnergyCalculator calculator) {
        this.profileService = profileService;
        this.calculator = calculator;
    }

    public record HealthGoalParameters(
            Double weightKg,
            Double heightCm,
            Integer age,
            String gender,
            String activityLevel,
            String goal,
            String dietaryRestrictions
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
        return new SkillMetadata(CODE, "健康目标规划", "查看/更新健康档案、计算目标热量、设置健康目标",
                Map.of(
                        "VIEW_PROFILE", RiskLevel.READ,
                        "CALCULATE_TARGET", RiskLevel.READ,
                        "UPDATE_PROFILE", RiskLevel.WRITE,
                        "SET_GOAL", RiskLevel.WRITE));
    }

    @Override
    public SkillResult<Object> handle(RequestContext context, SkillSession session, HealthGoalParameters parameters) {
        return switch (session.actionCode()) {
            case "VIEW_PROFILE" -> viewProfile(context, session);
            case "CALCULATE_TARGET" -> calculateTarget(context, session);
            case "UPDATE_PROFILE" -> updateProfile(context, session, parameters, false);
            case "SET_GOAL" -> updateProfile(context, session, parameters, true);
            default -> SkillResult.failure(CODE, VERSION, session.actionCode(), "UNKNOWN_ACTION",
                    "未知操作：" + session.actionCode(), context.traceId());
        };
    }

    @Override
    public SkillResult<Object> executeConfirmed(RequestContext context, SkillSession session,
            HealthGoalParameters parameters) {
        long userId = context.resolvedDatabaseUserId();
        Optional<UserHealthProfileRecord> existing = profileService.findByUserId(userId);
        UserHealthProfileRecord current = existing.orElse(null);
        try {
            UserHealthProfileRecord saved = profileService.saveOrUpdate(
                    userId,
                    supplied(parameters.weightKg(), current == null ? null : current.weightKg()),
                    supplied(parameters.heightCm(), current == null ? null : current.heightCm()),
                    supplied(parameters.age(), current == null ? null : current.age()),
                    supplied(normalizeGender(parameters.gender()), current == null ? null : current.gender()),
                    supplied(normalizeActivity(parameters.activityLevel()), current == null ? null : current.activityLevel()),
                    supplied(normalizeGoal(parameters.goal()), current == null ? null : current.goal()),
                    supplied(parameters.dietaryRestrictions(), current == null ? null : current.dietaryRestrictions()));
            String message = session.actionCode().equals("SET_GOAL")
                    ? "健康目标已更新：" + saved.goal() + "。"
                    : "健康档案已更新：体重 " + saved.weightKg() + "kg、身高 " + saved.heightCm()
                    + "cm、目标 " + saved.goal() + "。";
            return SkillResult.success(CODE, VERSION, session.actionCode(), saved, message, context.traceId());
        } catch (IllegalArgumentException exception) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), exception.getMessage(),
                    "健康档案字段无效", context.traceId());
        }
    }

    @Override
    public HealthGoalParameters fromParameters(Map<String, Object> parameters) {
        Map<String, Object> source = parameters == null ? Map.of() : parameters;
        String text = source.get("userText") == null ? "" : source.get("userText").toString();
        return new HealthGoalParameters(
                coalesce(number(source.get("weightKg")), weightFromText(text)),
                coalesce(number(source.get("heightCm")), heightFromText(text)),
                coalesce(intValue(source.get("age")), ageFromText(text)),
                coalesce(string(source.get("gender")), genderFromText(text)),
                coalesce(string(source.get("activityLevel")), activityFromText(text)),
                coalesce(string(source.get("goal")), goalFromText(text)),
                coalesce(string(source.get("dietaryRestrictions")), dietaryFromText(text))
        );
    }

    @Override
    public List<ExpectedInputSchema> expectedInputs(String actionCode) {
        return switch (actionCode) {
            case "UPDATE_PROFILE" -> List.of(new ExpectedInputSchema("profileUpdate", FieldType.FREE_TEXT,
                    true, null, null, List.of(), "请告诉我要修改哪些健康档案信息（例如：体重70公斤，目标减脂）"));
            case "SET_GOAL" -> List.of(new ExpectedInputSchema("goal", FieldType.ENUM, true, null, null,
                    List.of("FAT_LOSS", "MAINTENANCE", "MUSCLE_GAIN"), "你想设置什么目标？减脂 / 增肌 / 维持"));
            default -> List.of();
        };
    }

    private SkillResult<Object> viewProfile(RequestContext context, SkillSession session) {
        Optional<UserHealthProfileRecord> profile = profileService.findByUserId(context.resolvedDatabaseUserId());
        if (profile.isEmpty()) {
            return SkillResult.success(CODE, VERSION, session.actionCode(), Map.of(),
                    "还没有建立健康档案，可以先告诉我身高、体重、年龄、目标等信息。", context.traceId());
        }
        UserHealthProfileRecord record = profile.get();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("gender", record.gender());
        data.put("age", record.age());
        data.put("heightCm", record.heightCm());
        data.put("weightKg", record.weightKg());
        data.put("activityLevel", record.activityLevel());
        data.put("goal", record.goal());
        data.put("dietaryRestrictions", record.dietaryRestrictions());
        String message = "你的健康档案：性别 " + record.gender() + "，年龄 " + record.age() + " 岁，身高 "
                + record.heightCm() + "cm，体重 " + record.weightKg() + "kg，目标 " + record.goal()
                + "，忌口 " + (StringUtils.hasText(record.dietaryRestrictions()) ? record.dietaryRestrictions() : "无")
                + "。";
        return SkillResult.success(CODE, VERSION, session.actionCode(), data, message, context.traceId());
    }

    private SkillResult<Object> calculateTarget(RequestContext context, SkillSession session) {
        Optional<UserHealthProfileRecord> profile = profileService.findByUserId(context.resolvedDatabaseUserId());
        if (profile.isEmpty() || !completeProfile(profile.get())) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("healthProfile", "需要完整健康档案")),
                    "计算目标热量需要完整健康档案：性别、年龄、身高、体重、活动水平、目标。请先补充。",
                    context.traceId());
        }
        UserHealthProfileRecord record = profile.get();
        HealthEnergyCalculator.EnergyTargets targets = calculator.calculateTargets(
                com.example.ilinkbot.model.energy.BiologicalSex.valueOf(record.gender()),
                BigDecimal.valueOf(record.weightKg()),
                BigDecimal.valueOf(record.heightCm()),
                BigDecimal.valueOf(record.age()),
                com.example.ilinkbot.model.energy.ActivityLevel.valueOf(canonicalActivity(record.activityLevel())),
                com.example.ilinkbot.model.energy.EnergyGoal.valueOf(canonicalGoal(record.goal())));
        String message = "你的基础代谢约 " + targets.bmr() + " kcal，维持能量约 " + targets.maintenance()
                + " kcal，每日目标摄入约 " + targets.target() + " kcal。"
                + "这是参考估算，不构成医疗建议，也不等于实际摄入记录。";
        return SkillResult.success(CODE, VERSION, session.actionCode(), targets, message, context.traceId());
    }

    private SkillResult<Object> updateProfile(
            RequestContext context,
            SkillSession session,
            HealthGoalParameters parameters,
            boolean goalOnly
    ) {
        if (goalOnly && parameters.goal() == null) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("goal", "缺少目标")), "请告诉我要设置什么目标：减脂 / 增肌 / 维持。",
                    context.traceId());
        }
        if (!goalOnly && parameters.weightKg() == null && parameters.heightCm() == null && parameters.age() == null
                && parameters.gender() == null && parameters.activityLevel() == null && parameters.goal() == null
                && parameters.dietaryRestrictions() == null) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("profileUpdate", "缺少要修改的字段")),
                    "请告诉我要修改哪些健康档案信息（例如：体重70公斤，目标减脂）。", context.traceId());
        }
        Optional<UserHealthProfileRecord> existing = profileService.findByUserId(context.resolvedDatabaseUserId());
        UserHealthProfileRecord current = existing.orElse(null);
        Map<String, Object> before = profileMap(current);
        Map<String, Object> after = new LinkedHashMap<>(before);
        putIfPresent(after, "weightKg", parameters.weightKg());
        putIfPresent(after, "heightCm", parameters.heightCm());
        putIfPresent(after, "age", parameters.age());
        putIfPresent(after, "gender", normalizeGender(parameters.gender()));
        putIfPresent(after, "activityLevel", normalizeActivity(parameters.activityLevel()));
        putIfPresent(after, "goal", normalizeGoal(parameters.goal()));
        putIfPresent(after, "dietaryRestrictions", parameters.dietaryRestrictions());
        String summary = goalOnly
                ? "将设置健康目标为：" + after.get("goal")
                : "将更新健康档案：" + diffSummary(before, after);
        ActionPreview preview = new ActionPreview(session.actionCode(), summary, before, after);
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(), preview, null,
                summary + "。请明确回复“确认更新档案”或“确认修改目标”。", context.traceId());
    }

    private String diffSummary(Map<String, Object> before, Map<String, Object> after) {
        List<String> changes = new java.util.ArrayList<>();
        for (Map.Entry<String, Object> entry : after.entrySet()) {
            Object oldValue = before.get(entry.getKey());
            Object newValue = entry.getValue();
            if (newValue != null && !newValue.equals(oldValue)) {
                changes.add(entry.getKey() + " " + oldValue + "→" + newValue);
            }
        }
        return changes.isEmpty() ? "无变化" : String.join("；", changes);
    }

    private Map<String, Object> profileMap(UserHealthProfileRecord record) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (record == null) {
            return map;
        }
        // 只保留非空字段：预览 map 后续会经过 Map.copyOf，null 值会直接 NPE。
        putIfPresent(map, "gender", record.gender());
        putIfPresent(map, "age", record.age());
        putIfPresent(map, "heightCm", record.heightCm());
        putIfPresent(map, "weightKg", record.weightKg());
        putIfPresent(map, "activityLevel", record.activityLevel());
        putIfPresent(map, "goal", record.goal());
        putIfPresent(map, "dietaryRestrictions", record.dietaryRestrictions());
        return map;
    }

    private void putIfPresent(Map<String, Object> map, String key, Object value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    private boolean completeProfile(UserHealthProfileRecord record) {
        return record.gender() != null && record.age() != null && record.heightCm() != null
                && record.weightKg() != null && record.activityLevel() != null && record.goal() != null;
    }

    private Double weightFromText(String text) {
        Matcher matcher = WEIGHT.matcher(text == null ? "" : text);
        return matcher.find() ? Double.valueOf(matcher.group(1)) : null;
    }

    private Double heightFromText(String text) {
        Matcher matcher = HEIGHT.matcher(text == null ? "" : text);
        return matcher.find() ? Double.valueOf(matcher.group(1)) : null;
    }

    private Integer ageFromText(String text) {
        Matcher matcher = AGE.matcher(text == null ? "" : text);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private String genderFromText(String text) {
        if (text == null) {
            return null;
        }
        if (text.contains("男")) {
            return "MALE";
        }
        if (text.contains("女")) {
            return "FEMALE";
        }
        return null;
    }

    private String activityFromText(String text) {
        if (text == null) {
            return null;
        }
        if (text.contains("久坐")) {
            return "SEDENTARY";
        }
        if (text.contains("轻度")) {
            return "LIGHTLY_ACTIVE";
        }
        if (text.contains("中度")) {
            return "MODERATELY_ACTIVE";
        }
        if (text.contains("高度") || text.contains("非常活跃")) {
            return "VERY_ACTIVE";
        }
        if (text.contains("额外")) {
            return "EXTRA_ACTIVE";
        }
        return null;
    }

    private String goalFromText(String text) {
        if (text == null) {
            return null;
        }
        if (text.contains("减脂")) {
            return "FAT_LOSS";
        }
        if (text.contains("增肌")) {
            return "MUSCLE_GAIN";
        }
        if (text.contains("维持")) {
            return "MAINTENANCE";
        }
        return null;
    }

    private String dietaryFromText(String text) {
        if (text == null) {
            return null;
        }
        Matcher matcher = Pattern.compile("(?:忌口|不吃)([^，。；\\s]+)").matcher(text);
        return matcher.find() ? "不吃" + matcher.group(1) : null;
    }

    private String normalizeGoal(String goal) {
        String value = normalize(goal);
        if ("MAINTAIN".equals(value)) {
            return "MAINTENANCE";
        }
        if ("WEIGHT_GAIN".equals(value)) {
            return "MUSCLE_GAIN";
        }
        return value;
    }

    private String normalizeActivity(String activity) {
        String value = normalize(activity);
        return "EXTREMELY_ACTIVE".equals(value) ? "EXTRA_ACTIVE" : value;
    }

    private String normalizeGender(String gender) {
        String value = normalize(gender);
        if ("男".equals(value)) {
            return "MALE";
        }
        if ("女".equals(value)) {
            return "FEMALE";
        }
        return value;
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private String canonicalGoal(String value) {
        return "WEIGHT_GAIN".equals(value) ? "MUSCLE_GAIN" : value;
    }

    private String canonicalActivity(String value) {
        return "EXTREMELY_ACTIVE".equals(value) ? "EXTRA_ACTIVE" : value;
    }

    private <T> T supplied(T value, T existing) {
        return value != null ? value : existing;
    }

    private <T> T coalesce(T primary, T fallback) {
        return primary != null ? primary : fallback;
    }

    private Double number(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return Double.valueOf(value.toString());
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

    private String string(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return StringUtils.hasText(text) ? text : null;
    }
}
