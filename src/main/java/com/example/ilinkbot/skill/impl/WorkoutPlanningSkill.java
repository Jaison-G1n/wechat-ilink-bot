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
    private static final int VERSION = 1;
    private static final Pattern MINUTES = Pattern.compile("(\\d+)\\s*分钟");
    private static final Pattern DISTANCE = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*公里");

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

    public record WorkoutParameters(String type, Integer durationMinutes, Double distanceKm, String intensity) {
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
                        "VIEW_PLAN", RiskLevel.READ,
                        "RECORD_COMPLETION", RiskLevel.WRITE,
                        "VIEW_SUMMARY", RiskLevel.READ));
    }

    @Override
    public SkillResult<Object> handle(RequestContext context, SkillSession session, WorkoutParameters parameters) {
        return switch (session.actionCode()) {
            case "GENERATE_PLAN" -> generatePlan(context, session, parameters);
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
        long userId = context.resolvedDatabaseUserId();
        double weightKg;
        try {
            weightKg = profileService.getWeightKg(userId);
        } catch (RuntimeException exception) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "HEALTH_PROFILE_REQUIRED",
                    "记录运动前需要健康档案中的体重信息。", context.traceId());
        }
        RecordActivityRequest request = new RecordActivityRequest();
        request.setType(parameters.type());
        request.setDurationMinutes(parameters.durationMinutes());
        request.setDistanceKm(parameters.distanceKm());
        request.setIntensity(parameters.intensity());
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
        return new WorkoutParameters(type, minutes, distance, intensity);
    }

    @Override
    public List<ExpectedInputSchema> expectedInputs(String actionCode) {
        if ("GENERATE_PLAN".equals(actionCode)) {
            return List.of(new ExpectedInputSchema("durationMinutes", FieldType.INTEGER, true, null, null,
                    List.of(), "计划运动多长时间？例如：30分钟。"));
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
        if (profile.isEmpty() || profile.get().weightKg() == null || profile.get().goal() == null) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("healthProfile", "缺少健康档案")),
                    "生成运动计划需要健康档案中的体重和目标，请先补充。", context.traceId());
        }
        UserHealthProfileRecord record = profile.get();
        if (safetyService.shouldBlockWorkout(parameters.type())) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "HEALTH_SAFETY_BLOCKED",
                    "检测到当前第一人称健康风险症状，请停止运动并寻求专业帮助。", context.traceId());
        }
        UserHealthStatus status = new UserHealthStatus();
        status.setAgeYears(record.age());
        status.setSex(record.gender());
        status.setHeightCm(record.heightCm());
        status.setWeightKg(record.weightKg());
        status.setActivityLevel(canonicalActivity(record.activityLevel()));
        status.setGoal(canonicalGoal(record.goal()));
        EnergyOutResult energy = energyOutService.calculate(status, parameters.durationMinutes());
        if (!energy.success()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), energy.errorCode(),
                    energy.errorMessage(), context.traceId());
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
                + (parameters.intensity() != null ? "，强度 " + parameters.intensity() : "") + "。";
        ActionPreview preview = new ActionPreview(session.actionCode(), summary, Map.of(),
                Map.of("type", parameters.type(), "durationMinutes", parameters.durationMinutes()));
        return SkillResult.needsConfirmation(CODE, VERSION, session.actionCode(), preview, null,
                summary + " 请明确回复“确认记录运动”。", context.traceId());
    }

    private SkillResult<Object> viewSummary(RequestContext context, SkillSession session) {
        LocalDate today = LocalDate.now(clockProvider.clock());
        ExerciseSummaryResult summary = exerciseSummaryService.getDailySummary(
                context.resolvedDatabaseUserId(), today);
        if (!summary.success()) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), summary.errorCode(),
                    summary.errorMessage() == null ? "运动总结查询失败" : summary.errorMessage(), context.traceId());
        }
        String message = "今日运动总结：计划消耗 " + summary.plannedCalories() + " kcal，实际消耗 "
                + summary.actualCalories() + " kcal，完成率 " + Math.round(summary.completionRate()) + "%"
                + (StringUtils.hasText(summary.message()) ? "。" + summary.message() : "。");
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
}
