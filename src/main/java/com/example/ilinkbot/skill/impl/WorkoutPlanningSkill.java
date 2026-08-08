package com.example.ilinkbot.skill.impl;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.db.model.WorkoutPlanRecord;
import com.example.ilinkbot.db.repository.WorkoutPlanRepository;
import com.example.ilinkbot.model.exercise.ActivityEnergyResult;
import com.example.ilinkbot.model.exercise.EnergyOutResult;
import com.example.ilinkbot.model.exercise.ExerciseSummaryResult;
import com.example.ilinkbot.model.exercise.RecordActivityRequest;
import com.example.ilinkbot.model.exercise.UserHealthStatus;
import com.example.ilinkbot.model.exercise.WorkoutPlan;
import com.example.ilinkbot.model.exercise.WorkoutPlan.WorkoutItem;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.FieldType;
import com.example.ilinkbot.routing.MissingField;
import com.example.ilinkbot.service.exercise.ActivityRecordService;
import com.example.ilinkbot.service.exercise.EnergyOutService;
import com.example.ilinkbot.service.exercise.ExerciseSummaryService;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.exercise.WorkoutPlanService;
import com.example.ilinkbot.service.health.HealthSafetyService;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.ConfirmableBusinessSkill;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.api.SkillInputSchemaProvider;
import com.example.ilinkbot.skill.api.SkillMetadata;
import com.example.ilinkbot.skill.api.SkillParameterCodec;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 运动规划：生成计划不写记录；“准备跑5公里”不落库；“刚跑完5公里”进入确认后幂等写入。 */
@Component
public class WorkoutPlanningSkill implements
        ConfirmableBusinessSkill<WorkoutPlanningSkill.WorkoutParameters, Object>,
        SkillParameterCodec<WorkoutPlanningSkill.WorkoutParameters>,
        SkillInputSchemaProvider {

    public static final String CODE = "WORKOUT_PLANNING";
    public static final String ACTION_SAVE_DAILY_PLAN = "SAVE_DAILY_PLAN";
    private static final int VERSION = 1;
    private static final String DEFAULT_INTENSITY = "MODERATE";
    private static final Pattern MINUTES = Pattern.compile("(\\d+)\\s*分钟");
    private static final Pattern DISTANCE = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*公里");
    private static final ObjectMapper STEP_MAPPER = new ObjectMapper();

    private final WorkoutPlanService workoutPlanService;
    private final WorkoutPlanRepository workoutPlanRepository;
    private final EnergyOutService energyOutService;
    private final UserHealthProfileService profileService;
    private final ActivityRecordService activityRecordService;
    private final ExerciseSummaryService exerciseSummaryService;
    private final HealthSafetyService safetyService;
    private final ClockProvider clockProvider;

    public WorkoutPlanningSkill(
            WorkoutPlanService workoutPlanService,
            WorkoutPlanRepository workoutPlanRepository,
            EnergyOutService energyOutService,
            UserHealthProfileService profileService,
            ActivityRecordService activityRecordService,
            ExerciseSummaryService exerciseSummaryService,
            HealthSafetyService safetyService,
            ClockProvider clockProvider
    ) {
        this.workoutPlanService = workoutPlanService;
        this.workoutPlanRepository = workoutPlanRepository;
        this.energyOutService = energyOutService;
        this.profileService = profileService;
        this.activityRecordService = activityRecordService;
        this.exerciseSummaryService = exerciseSummaryService;
        this.safetyService = safetyService;
        this.clockProvider = clockProvider;
    }

    public record WorkoutParameters(String type, Integer durationMinutes, Double distanceKm, String intensity,
                                    String activityLevel) {
        public WorkoutParameters(String type, Integer durationMinutes, Double distanceKm, String intensity) {
            this(type, durationMinutes, distanceKm, intensity, null);
        }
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
        return new SkillMetadata(CODE, "运动规划", "生成/查看运动计划，记录实际运动，查看运动总结",
                Map.of(
                        "GENERATE_PLAN", RiskLevel.GENERATE,
                        "SAVE_DAILY_PLAN", RiskLevel.WRITE,
                        "VIEW_PLAN", RiskLevel.READ,
                        "RECORD_COMPLETION", RiskLevel.WRITE,
                        "VIEW_SUMMARY", RiskLevel.READ));
    }

    @Override
    public SkillResult<Object> handle(RequestContext context, SkillSession session, WorkoutParameters parameters) {
        return switch (session.actionCode()) {
            case "GENERATE_PLAN" -> generatePlan(context, session, parameters);
            case ACTION_SAVE_DAILY_PLAN -> saveDailyPlan(context, session);
            case "VIEW_PLAN" -> viewPlan(context, session);
            case "RECORD_COMPLETION" -> recordCompletion(context, session, parameters);
            case "VIEW_SUMMARY" -> viewSummary(context, session);
            default -> SkillResult.failure(CODE, VERSION, session.actionCode(), "UNKNOWN_ACTION",
                    "未知操作：" + session.actionCode(), context.traceId());
        };
    }

    @Override
    public SkillResult<Object> executeConfirmed(RequestContext context, SkillSession session,
            WorkoutParameters parameters) {
        if (ACTION_SAVE_DAILY_PLAN.equals(session.actionCode())) {
            return executeSaveDailyPlan(context, session);
        }
        long userId = context.resolvedDatabaseUserId();
        double weightKg;
        try {
            weightKg = profileService.getWeightKg(userId);
        } catch (RuntimeException exception) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(),
                    "记录运动前需要健康档案中的体重信息，请先设置健康档案（例如：体重70kg）。",
                    "HEALTH_PROFILE_REQUIRED",
                    "记录运动前需要健康档案中的体重信息。", context.traceId());
        }
        RecordActivityRequest request = new RecordActivityRequest();
        request.setType(parameters.type());
        request.setDurationMinutes(parameters.durationMinutes());
        request.setDistanceKm(parameters.distanceKm());
        request.setIntensity(effectiveIntensity(parameters));
        ActivityEnergyResult result = activityRecordService.record(userId, request, weightKg);
        if (!result.success()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), result.errorCode(),
                    result.errorMessage() == null ? "运动记录保存失败" : result.errorMessage(), context.traceId());
        }
        String message = "已记录本次运动：" + result.activityType() + " " + result.durationMinutes() + " 分钟"
                + (result.distanceKm() != null ? "，约 " + result.distanceKm() + " 公里" : "")
                + "，预计消耗约 " + result.activityCalories() + " kcal。";
        return SkillResult.success(CODE, VERSION, session.actionCode(), result, message, context.traceId());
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

    /** 把刚生成的计划候选确认为今日运动目标（写计划 + PLANNED 账，不写实际运动记录）。 */
    private SkillResult<Object> saveDailyPlan(RequestContext context, SkillSession session) {
        Optional<WorkoutPlan> candidate = latestGeneratedPlan(session);
        if (candidate.isEmpty()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(),
                    "请先生成运动计划（例如：准备跑5公里，30分钟），再把它设为目标。",
                    "NO_PLAN_CANDIDATE", "no generated plan candidate", context.traceId());
        }
        WorkoutPlan plan = candidate.get();
        String summary = "将把今日运动目标设为：计划消耗约 " + plan.totalEstimatedCalories() + " kcal"
                + "（" + plan.workouts().size() + " 项训练，不会写入实际运动记录）。";
        Map<String, Object> after = new LinkedHashMap<>();
        if (plan.planId() != null) {
            after.put("planId", plan.planId());
        }
        after.put("totalEstimatedCalories", plan.totalEstimatedCalories());
        ActionPreview preview = new ActionPreview(session.actionCode(), summary, Map.of(),
                after);
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(), preview, null,
                summary + " 请明确回复“确认设置目标”。", context.traceId());
    }

    private SkillResult<Object> executeSaveDailyPlan(RequestContext context, SkillSession session) {
        Optional<WorkoutPlan> candidate = latestGeneratedPlan(session);
        if (candidate.isEmpty()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(),
                    "计划候选已失效，请先生成运动计划。",
                    "NO_PLAN_CANDIDATE", "no generated plan candidate", context.traceId());
        }
        long userId = context.resolvedDatabaseUserId();
        String today = LocalDate.now(clockProvider.clock()).toString();
        Optional<WorkoutPlanRecord> existing = workoutPlanRepository.findLatestByUserIdAndDate(userId, today);
        if (existing.isPresent()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(),
                    "今日已设置运动计划目标（计划消耗约 " + existing.get().totalTargetCalories() + " kcal），不会重复叠加。",
                    "PLAN_ALREADY_SET", "daily plan already set", context.traceId());
        }
        WorkoutPlan saved = workoutPlanService.save(userId, candidate.get());
        if (!saved.success()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(),
                    "运动计划保存失败，请稍后重试。",
                    saved.errorCode(), saved.errorMessage() == null ? "plan save failed" : saved.errorMessage(),
                    context.traceId());
        }
        String message = "已设置今日运动目标：计划消耗约 " + saved.totalEstimatedCalories() + " kcal。"
                + "完成实际运动后，可用“查看我的运动记录”查看完成率。";
        return SkillResult.success(CODE, VERSION, session.actionCode(), saved, message, context.traceId());
    }

    private Optional<WorkoutPlan> latestGeneratedPlan(SkillSession session) {
        for (int i = session.stepOutputs().size() - 1; i >= 0; i--) {
            Map<String, Object> output = session.stepOutputs().get(i);
            if (!"GENERATE_PLAN".equals(output.get("actionCode")) || output.get("data") == null) {
                continue;
            }
            try {
                return Optional.of(STEP_MAPPER.convertValue(output.get("data"), WorkoutPlan.class));
            } catch (IllegalArgumentException exception) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    @Override
    public WorkoutParameters fromParameters(Map<String, Object> parameters) {
        Map<String, Object> source = parameters == null ? Map.of() : parameters;
        String text = source.get("userText") == null ? "" : source.get("userText").toString();
        String type = string(source.get("type"));
        if (type == null) {
            if (text.contains("跑")) {
                type = "RUNNING";
            } else if (text.contains("骑")) {
                type = "CYCLING";
            } else if (text.contains("游")) {
                type = "SWIMMING";
            } else if (text.contains("走")) {
                type = "WALKING";
            }
        }
        Integer minutes = intValue(source.get("durationMinutes"));
        if (minutes == null) {
            Matcher matcher = MINUTES.matcher(text);
            if (matcher.find()) {
                minutes = Integer.valueOf(matcher.group(1));
            }
        }
        Double distance = number(source.get("distanceKm"));
        if (distance == null) {
            Matcher matcher = DISTANCE.matcher(text);
            if (matcher.find()) {
                distance = Double.valueOf(matcher.group(1));
            }
        }
        String intensity = string(source.get("intensity"));
        if (intensity == null && text.contains("低强度")) {
            intensity = "LOW";
        } else if (intensity == null && text.contains("高强度")) {
            intensity = "HIGH";
        } else if (intensity == null && text.contains("中等强度")) {
            intensity = "MODERATE";
        }
        String activityLevel = coalesce(string(source.get("activityLevel")), activityFromText(text));
        return new WorkoutParameters(type, minutes, distance, intensity, activityLevel);
    }

    @Override
    public List<ExpectedInputSchema> expectedInputs(String actionCode) {
        if ("GENERATE_PLAN".equals(actionCode)) {
            return List.of(
                    new ExpectedInputSchema("durationMinutes", FieldType.INTEGER, true, null, null,
                            List.of(), "计划运动多长时间？例如：30分钟。"),
                    new ExpectedInputSchema("activityLevel", FieldType.ENUM, false, null, null,
                            List.of("SEDENTARY", "LIGHTLY_ACTIVE", "MODERATELY_ACTIVE", "VERY_ACTIVE", "EXTRA_ACTIVE"),
                            "你的活动水平是？久坐 / 轻度 / 中度 / 高度 / 额外活动"));
        }
        if ("RECORD_COMPLETION".equals(actionCode)) {
            return List.of(
                    new ExpectedInputSchema("type", FieldType.ENUM, true, null, null,
                            List.of("RUNNING", "WALKING", "CYCLING", "SWIMMING", "STRENGTH"),
                            "运动类型是什么？跑步 / 走路 / 骑行 / 游泳 / 力量"),
                    new ExpectedInputSchema("durationMinutes", FieldType.INTEGER, true, null, null,
                            List.of(), "运动了多长时间？"),
                    new ExpectedInputSchema("distanceKm", FieldType.DISTANCE, false, null, "km",
                            List.of(), "跑了多远（公里）？"));
        }
        return List.of();
    }

    private SkillResult<Object> generatePlan(RequestContext context, SkillSession session,
            WorkoutParameters parameters) {
        if (parameters.durationMinutes() == null || parameters.durationMinutes() <= 0) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("durationMinutes", "缺少运动时长")),
                    "计划运动多长时间？例如：30分钟。", context.traceId());
        }
        long userId = context.resolvedDatabaseUserId();
        Optional<UserHealthProfileRecord> profile = profileService.findByUserId(userId);
        if (profile.isEmpty()) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("healthProfile", "缺少健康档案")),
                    "生成运动计划需要健康档案，请先提供身高、体重、年龄、性别和目标。", context.traceId());
        }
        UserHealthProfileRecord record = profile.get();
        if (record.weightKg() == null || record.goal() == null || record.gender() == null
                || record.age() == null || record.heightCm() == null) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("healthProfile", "健康档案不完整")),
                    "生成运动计划需要完整的健康档案（性别、年龄、身高、体重、目标），请先补充。", context.traceId());
        }
        String activityLevel = parameters.activityLevel() != null
                ? canonicalActivity(parameters.activityLevel())
                : canonicalActivity(record.activityLevel());
        if (activityLevel == null) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("activityLevel", "缺少活动水平")),
                    "生成运动计划还需要你的活动水平（久坐 / 轻度 / 中度 / 高度 / 额外活动），请补充，例如：中度活动。",
                    context.traceId());
        }
        if (safetyService.shouldBlockWorkout(parameters.type())) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "HEALTH_SAFETY_BLOCKED",
                    "检测到当前第一人称健康风险症状，请停止运动并寻求专业帮助。", context.traceId());
        }
        UserHealthStatus status = new UserHealthStatus();
        status.setAgeYears(record.age());
        status.setSex(record.gender());
        status.setHeightCm(record.heightCm());
        status.setWeightKg(record.weightKg());
        status.setActivityLevel(activityLevel);
        status.setGoal(canonicalGoal(record.goal()));
        EnergyOutResult energy = energyOutService.calculate(status, parameters.durationMinutes());
        if (!energy.success()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(),
                    "运动计划生成失败，请稍后重试。",
                    energy.errorCode(), energy.errorMessage() == null ? "plan generation failed" : energy.errorMessage(),
                    context.traceId());
        }
        WorkoutPlanRequest request = new WorkoutPlanRequest();
        request.setTargetCalories(energy.plannedExerciseCalories());
        request.setWeightKg(record.weightKg());
        request.setGoal(canonicalGoal(record.goal()));
        request.setAvailableMinutes(parameters.durationMinutes());
        request.setMaxIntensity(parameters.intensity());
        WorkoutPlan plan = workoutPlanService.generate(request);
        if (!plan.success()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), plan.errorCode(),
                    plan.errorMessage(), context.traceId());
        }
        String message = "已生成训练计划（仅规划，未写入运动记录）：\n" + formatPlan(plan)
                + "\n预计消耗约 " + plan.totalEstimatedCalories() + " kcal。";
        return SkillResult.success(CODE, VERSION, session.actionCode(), plan, message, context.traceId());
    }

    private SkillResult<Object> viewPlan(RequestContext context, SkillSession session) {
        LocalDate today = LocalDate.now(clockProvider.clock());
        Optional<WorkoutPlanRecord> record = workoutPlanRepository.findLatestByUserIdAndDate(
                context.resolvedDatabaseUserId(), today.toString());
        if (record.isEmpty()) {
            return SkillResult.success(CODE, VERSION, session.actionCode(), Map.of(),
                    "今天还没有保存的运动计划。", context.traceId());
        }
        WorkoutPlanRecord plan = record.get();
        return SkillResult.success(CODE, VERSION, session.actionCode(), plan,
                "今天的运动计划（" + plan.status() + "）：目标消耗约 " + plan.totalTargetCalories() + " kcal。",
                context.traceId());
    }

    private SkillResult<Object> recordCompletion(RequestContext context, SkillSession session,
            WorkoutParameters parameters) {
        if (parameters.type() == null || parameters.durationMinutes() == null) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("type", "缺少运动类型"),
                            new MissingField("durationMinutes", "缺少运动时长")),
                    "请告诉我运动类型和时长，例如：跑步30分钟。", context.traceId());
        }
        String summary = "将记录本次运动：" + parameters.type() + " " + parameters.durationMinutes() + " 分钟"
                + (parameters.distanceKm() != null ? "，约 " + parameters.distanceKm() + " 公里" : "")
                + "，强度 " + intensityLabel(parameters) + "。";
        ActionPreview preview = new ActionPreview(session.actionCode(), summary, Map.of(),
                Map.of("type", parameters.type(), "durationMinutes", parameters.durationMinutes(),
                        "intensity", effectiveIntensity(parameters)));
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(), preview, null,
                summary + " 请明确回复“确认记录运动”。", context.traceId());
    }

    /** 用户未说明强度时按中等强度估算，避免确认执行阶段因缺 intensity 失败。 */
    private String effectiveIntensity(WorkoutParameters parameters) {
        if (parameters.intensity() != null && !parameters.intensity().isBlank()) {
            return parameters.intensity();
        }
        return DEFAULT_INTENSITY;
    }

    private String intensityLabel(WorkoutParameters parameters) {
        return parameters.intensity() != null ? parameters.intensity() : "中等强度（未说明，按默认估算）";
    }

    private SkillResult<Object> viewSummary(RequestContext context, SkillSession session) {
        LocalDate today = LocalDate.now(clockProvider.clock());
        ExerciseSummaryResult summary = exerciseSummaryService.getDailySummary(
                context.resolvedDatabaseUserId(), today);
        if (!summary.success()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), summary.errorCode(),
                    summary.errorMessage() == null ? "运动总结查询失败" : summary.errorMessage(), context.traceId());
        }
        String message;
        if (summary.completionRate() == null) {
            // 今日未设置计划目标：不展示误导性的 0% 完成率。
            message = "今日运动总结：实际消耗 " + summary.actualCalories() + " kcal。"
                    + (StringUtils.hasText(summary.message()) ? summary.message() : "");
        } else {
            message = "今日运动总结：计划消耗 " + summary.plannedCalories() + " kcal，实际消耗 "
                    + summary.actualCalories() + " kcal，完成率 " + Math.round(summary.completionRate()) + "%"
                    + (StringUtils.hasText(summary.message()) ? "。" + summary.message() : "。");
        }
        return SkillResult.success(CODE, VERSION, session.actionCode(), summary, message, context.traceId());
    }

    private String formatPlan(WorkoutPlan plan) {
        StringBuilder reply = new StringBuilder();
        int index = 1;
        for (WorkoutItem item : plan.workouts()) {
            reply.append(index++).append(". ").append(item.name())
                    .append("（").append(item.type()).append("，")
                    .append(item.durationMinutes()).append(" 分钟，")
                    .append(item.intensity()).append("强度，约 ")
                    .append(item.estimatedCaloriesBurned()).append(" kcal）\n");
        }
        return reply.toString().trim();
    }

    private String canonicalGoal(String value) {
        if ("MAINTAIN".equals(value)) {
            return "MAINTENANCE";
        }
        return "WEIGHT_GAIN".equals(value) ? "MUSCLE_GAIN" : value;
    }

    private String canonicalActivity(String value) {
        return "EXTREMELY_ACTIVE".equals(value) ? "EXTRA_ACTIVE" : value;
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
        return StringUtils.hasText(text) ? text.toUpperCase(java.util.Locale.ROOT) : null;
    }

    private <T> T coalesce(T primary, T fallback) {
        return primary != null ? primary : fallback;
    }
}
