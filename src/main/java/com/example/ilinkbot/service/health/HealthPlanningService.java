package com.example.ilinkbot.service.health;

import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.model.energy.ActivityLevel;
import com.example.ilinkbot.model.energy.BiologicalSex;
import com.example.ilinkbot.model.energy.EnergyGoal;
import com.example.ilinkbot.model.energy.EnergyInRequest;
import com.example.ilinkbot.model.energy.EnergyInResult;
import com.example.ilinkbot.model.exercise.EnergyOutResult;
import com.example.ilinkbot.model.exercise.RecordActivityRequest;
import com.example.ilinkbot.model.exercise.UserHealthStatus;
import com.example.ilinkbot.model.exercise.WorkoutPlan;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import com.example.ilinkbot.model.health.HealthPlanningRequest;
import com.example.ilinkbot.model.health.HealthPlanningResult;
import com.example.ilinkbot.model.health.HealthPlanningResult.ProfileSummary;
import com.example.ilinkbot.model.nutrition.NutritionIngredient;
import com.example.ilinkbot.model.nutrition.NutritionRequest;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.example.ilinkbot.service.energy.EnergyInService;
import com.example.ilinkbot.service.exercise.ActivityRecordService;
import com.example.ilinkbot.service.exercise.EnergyOutService;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.exercise.WorkoutPlanService;
import com.example.ilinkbot.service.nutrition.NutritionService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.recipe.RecipeService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class HealthPlanningService {
    private static final int MAX_ADJUSTMENTS = 2;
    private static final Set<String> PANTRY_STAPLES = Set.of(
            "盐", "食盐", "糖", "白糖", "生抽", "老抽", "酱油", "醋", "料酒", "蚝油",
            "食用油", "油", "淀粉", "玉米淀粉", "胡椒粉", "花椒", "葱", "大葱", "姜", "生姜", "蒜", "大蒜");

    private final BotUserResolver userResolver;
    private final UserHealthProfileService profileService;
    private final EnergyInService energyInService;
    private final PantryService pantryService;
    private final RecipeService recipeService;
    private final NutritionService nutritionService;
    private final EnergyOutService energyOutService;
    private final WorkoutPlanService workoutPlanService;
    private final ActivityRecordService activityRecordService;
    private final HealthSafetyService safetyService;

    public HealthPlanningService(BotUserResolver userResolver, UserHealthProfileService profileService,
            EnergyInService energyInService, PantryService pantryService, RecipeService recipeService,
            NutritionService nutritionService, EnergyOutService energyOutService,
            WorkoutPlanService workoutPlanService, ActivityRecordService activityRecordService,
            HealthSafetyService safetyService) {
        this.userResolver = userResolver;
        this.profileService = profileService;
        this.energyInService = energyInService;
        this.pantryService = pantryService;
        this.recipeService = recipeService;
        this.nutritionService = nutritionService;
        this.energyOutService = energyOutService;
        this.workoutPlanService = workoutPlanService;
        this.activityRecordService = activityRecordService;
        this.safetyService = safetyService;
    }

    public HealthPlanningResult plan(String ilinkUserId, HealthPlanningRequest request) {
        if (request == null || request.peopleCount() == null || request.availableMinutes() == null) {
            return HealthPlanningResult.failure("INSUFFICIENT_DATA", "缺少健康规划必要信息",
                    missingRequestFields(request), List.of());
        }
        long userId;
        try {
            userId = userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (BotUserResolver.UserContextRequiredException exception) {
            return HealthPlanningResult.failure("USER_CONTEXT_REQUIRED", exception.getMessage(), List.of(), List.of());
        }
        UserHealthProfileRecord profile = profileService.findByUserId(userId).orElse(null);
        if (profile == null) {
            return HealthPlanningResult.failure("HEALTH_PROFILE_REQUIRED", "请先补充健康档案",
                    List.of("healthProfile"), List.of());
        }
        List<String> profileMissing = missingProfileFields(profile);
        if (!profileMissing.isEmpty()) {
            return HealthPlanningResult.failure("INCOMPLETE_HEALTH_PROFILE", "健康档案不完整",
                    profileMissing, legacyWarnings(profile));
        }

        List<String> warnings = new ArrayList<>(legacyWarnings(profile));
        EnergyInResult energyIn = energyInService.calculate(toEnergyInRequest(profile));
        if (!energyIn.success()) {
            return HealthPlanningResult.failure(energyIn.errorCode(), energyIn.errorMessage(),
                    energyIn.missingFields(), warnings);
        }

        double[] dinnerRange = dinnerRange(energyIn.targetIntakeKcal(), request.consumedCalories(), warnings);
        MealOutcome meal = planMeal(userId, request, dinnerRange, warnings);
        ActivityOutcome actual = calculateCompletedActivities(userId, profile.weightKg(), request, warnings);
        WorkoutOutcome workout = planWorkout(userId, profile, request, warnings);

        boolean success = meal.plan() != null && meal.plan().success()
                && workout.plan() != null && workout.plan().success();
        return new HealthPlanningResult(success, summary(profile), energyIn, dinnerRange[0], dinnerRange[1],
                meal.plan(), meal.nutrition(), workout.energy(), workout.plan(), actual.calories(),
                combine(meal.adjustments(), workout.adjustments()), warnings, List.of(),
                success ? null : "PLANNING_PARTIAL", success ? null : "部分健康规划未能满足全部约束");
    }

    private MealOutcome planMeal(long userId, HealthPlanningRequest request, double[] range, List<String> warnings) {
        UserRecipeRequest recipeRequest = new UserRecipeRequest();
        recipeRequest.setPeopleCount(request.peopleCount());
        recipeRequest.setBudget(request.budget());
        recipeRequest.setAvoidFood(request.dietaryRestrictions());
        recipeRequest.setDishRequirement("两荤一素，晚餐目标热量约"
                + round((range[0] + range[1]) / 2) + "kcal");
        List<PantryItem> pantry = pantry(userId, request);
        Set<String> fingerprints = new HashSet<>();
        List<String> adjustments = new ArrayList<>();
        RecipePlanResult selected = null;
        NutritionResult selectedNutrition = null;
        RecipePlanResult bestCompletePlan = null;
        NutritionResult bestCompleteNutrition = null;
        double bestDeviation = Double.MAX_VALUE;
        String feedback = null;

        for (int attempt = 0; attempt <= MAX_ADJUSTMENTS; attempt++) {
            RecipePlanResult candidate = recipeService.generate(recipeRequest, pantry, feedback);
            if (!candidate.success()) {
                selected = candidate;
                break;
            }
            String fingerprint = mealFingerprint(candidate);
            if (!fingerprints.add(fingerprint)) {
                warnings.add("菜单连续重复，已停止调整。");
                break;
            }
            NutritionResult nutrition = nutrition(candidate, request.peopleCount());
            selected = candidate;
            selectedNutrition = nutrition;
            if (!nutrition.calculationComplete()) {
                warnings.add("菜单包含未知营养数据，不能判断是否位于目标热量范围。");
                feedback = "请改用可明确计算克数和营养的常见食材";
                if (attempt < MAX_ADJUSTMENTS) adjustments.add("因营养数据不完整调整菜单");
                continue;
            }
            double calories = nutrition.totalCalories().doubleValue();
            double midpoint = (range[0] + range[1]) / 2;
            double deviation = Math.abs(calories - midpoint);
            if (deviation < bestDeviation) {
                bestDeviation = deviation;
                bestCompletePlan = candidate;
                bestCompleteNutrition = nutrition;
            }
            if (calories >= range[0] && calories <= range[1]) break;
            feedback = calories > range[1] ? "减少份量或替换高热量菜品" : "适当增加健康食材份量";
            if (attempt < MAX_ADJUSTMENTS) adjustments.add("菜单热量偏离目标，执行第" + (attempt + 1) + "次调整");
        }
        if (bestCompletePlan != null) {
            selected = bestCompletePlan;
            selectedNutrition = bestCompleteNutrition;
        }
        return new MealOutcome(selected, selectedNutrition, adjustments);
    }

    private WorkoutOutcome planWorkout(long userId, UserHealthProfileRecord profile,
            HealthPlanningRequest request, List<String> warnings) {
        UserHealthStatus status = toHealthStatus(profile);
        EnergyOutResult energy = energyOutService.calculate(status, request.availableMinutes());
        if (!energy.success()) return new WorkoutOutcome(energy, WorkoutPlan.failure(energy.errorCode(), energy.errorMessage()), List.of());
        if (safetyService.shouldBlockWorkout(request.userStatement())) {
            warnings.add("检测到当前第一人称健康风险症状，已停止生成运动计划，请停止运动并寻求专业帮助。");
            return new WorkoutOutcome(energy,
                    WorkoutPlan.failure("HEALTH_SAFETY_BLOCKED", "请停止运动并及时寻求专业帮助"), List.of());
        }

        WorkoutPlanRequest workoutRequest = new WorkoutPlanRequest();
        workoutRequest.setTargetCalories(energy.plannedExerciseCalories());
        workoutRequest.setWeightKg(profile.weightKg());
        workoutRequest.setGoal(canonicalGoal(profile.goal()));
        workoutRequest.setAvailableMinutes(request.availableMinutes());
        workoutRequest.setEquipment(request.equipment());
        workoutRequest.setLocation(request.location());
        workoutRequest.setMaxIntensity(request.maxIntensity());
        Set<String> fingerprints = new HashSet<>();
        List<String> adjustments = new ArrayList<>();
        WorkoutPlan selected = null;
        String feedback = null;
        for (int attempt = 0; attempt <= MAX_ADJUSTMENTS; attempt++) {
            WorkoutPlan candidate = workoutPlanService.generate(workoutRequest, feedback);
            selected = candidate;
            if (!candidate.success()) break;
            if (!fingerprints.add(workoutFingerprint(candidate))) {
                warnings.add("运动计划连续重复，已停止调整。");
                break;
            }
            String violation = workoutViolation(candidate, request, energy);
            if (violation == null) break;
            if ("ENERGY_DEVIATION".equals(violation)) {
                warnings.add("运动消耗与参考目标存在偏差，已保留符合时长和强度要求的方案，消耗以代码重算值为准。");
                break;
            }
            feedback = violation;
            if (attempt < MAX_ADJUSTMENTS) adjustments.add("运动约束未满足，执行第" + (attempt + 1) + "次调整：" + violation);
        }
        if (selected != null && selected.success() && request.saveWorkoutPlan()) {
            selected = workoutPlanService.save(userId, selected);
        }
        return new WorkoutOutcome(energy, selected, adjustments);
    }

    private ActivityOutcome calculateCompletedActivities(long userId, double weightKg,
            HealthPlanningRequest request, List<String> warnings) {
        double total = 0;
        for (RecordActivityRequest activity : request.completedActivities()) {
            var estimate = energyOutService.estimate(activity.getType(), activity.getIntensity(), weightKg,
                    activity.getDurationMinutes());
            if (!estimate.success()) {
                warnings.add("本轮实际运动未计入：" + estimate.errorCode());
                continue;
            }
            total += estimate.estimatedCaloriesBurned();
            if (request.persistCompletedActivities()) {
                var saved = activityRecordService.record(userId, activity, weightKg);
                if (!saved.success()) warnings.add("实际运动保存失败：" + saved.errorCode());
            }
        }
        return new ActivityOutcome(round(total));
    }

    private NutritionResult nutrition(RecipePlanResult plan, int servings) {
        List<NutritionIngredient> ingredients = plan.menu().stream()
                .flatMap(item -> item.getIngredients().stream())
                .filter(item -> !PANTRY_STAPLES.contains(item.name().trim()))
                .map(item -> new NutritionIngredient(item.name(), item.quantity(), item.unit())).toList();
        return nutritionService.calculate(new NutritionRequest(ingredients, servings));
    }

    private List<PantryItem> pantry(long userId, HealthPlanningRequest request) {
        List<PantryItem> result = new ArrayList<>();
        PantryResult stored = pantryService.listByDatabaseUserId(userId);
        if (stored.success() && stored.items() != null) {
            stored.items().forEach(item -> {
                PantryItem value = new PantryItem();
                value.setName(item.name());
                value.setQuantity(item.quantity().stripTrailingZeros().toPlainString() + item.unit());
                result.add(value);
            });
        }
        request.availableIngredients().forEach(item -> {
            PantryItem value = new PantryItem();
            value.setName(item.name());
            value.setQuantity(item.quantity() == null ? "数量未提供"
                    : item.quantity().stripTrailingZeros().toPlainString() + item.unit());
            result.add(value);
        });
        return List.copyOf(result);
    }

    private String workoutViolation(WorkoutPlan plan, HealthPlanningRequest request, EnergyOutResult energy) {
        int totalMinutes = plan.workouts().stream().mapToInt(item -> item.durationMinutes() == null ? 0 : item.durationMinutes()).sum();
        if (totalMinutes > request.availableMinutes()) return "总时长超过可用时间";
        if (request.maxIntensity() != null && plan.workouts().stream()
                .anyMatch(item -> intensity(item.intensity()) > intensity(request.maxIntensity()))) {
            return "强度超过用户上限";
        }
        double calories = plan.totalEstimatedCalories();
        if (calories < energy.minCalories() || calories > energy.maxCalories()) return "ENERGY_DEVIATION";
        return null;
    }

    private int intensity(String value) {
        return switch (value == null ? "" : value.toUpperCase(Locale.ROOT)) {
            case "LOW" -> 1;
            case "MODERATE", "MEDIUM" -> 2;
            case "HIGH" -> 3;
            default -> Integer.MAX_VALUE;
        };
    }

    private double[] dinnerRange(BigDecimal dailyTarget, Double consumed, List<String> warnings) {
        double target = dailyTarget.doubleValue();
        if (consumed == null) {
            warnings.add("REFERENCE_INTAKE_ASSUMPTION：摄入未知，晚餐按每日目标25%-35%提供参考范围。");
            return new double[]{round(target * .25), round(target * .35)};
        }
        double remaining = Math.max(0, target - consumed);
        return new double[]{round(remaining * .85), round(remaining * 1.15)};
    }

    private EnergyInRequest toEnergyInRequest(UserHealthProfileRecord profile) {
        return new EnergyInRequest(BiologicalSex.valueOf(profile.gender()), BigDecimal.valueOf(profile.age()),
                BigDecimal.valueOf(profile.heightCm()), BigDecimal.valueOf(profile.weightKg()),
                ActivityLevel.valueOf(canonicalActivity(profile.activityLevel())),
                EnergyGoal.valueOf(canonicalGoal(profile.goal())));
    }

    private UserHealthStatus toHealthStatus(UserHealthProfileRecord profile) {
        UserHealthStatus status = new UserHealthStatus();
        status.setAgeYears(profile.age());
        status.setSex(profile.gender());
        status.setHeightCm(profile.heightCm());
        status.setWeightKg(profile.weightKg());
        status.setActivityLevel(canonicalActivity(profile.activityLevel()));
        status.setGoal(canonicalGoal(profile.goal()));
        status.setDietaryRestrictions(profile.dietaryRestrictions());
        return status;
    }

    private ProfileSummary summary(UserHealthProfileRecord profile) {
        return new ProfileSummary(profile.gender(), profile.age(), profile.heightCm(), profile.weightKg(),
                canonicalGoal(profile.goal()), canonicalActivity(profile.activityLevel()), profile.dietaryRestrictions());
    }

    private List<String> missingProfileFields(UserHealthProfileRecord profile) {
        List<String> fields = new ArrayList<>();
        if (profile.gender() == null) fields.add("profile.sex");
        if (profile.age() == null) fields.add("profile.age");
        if (profile.heightCm() == null) fields.add("profile.heightCm");
        if (profile.weightKg() == null) fields.add("profile.weightKg");
        if (profile.activityLevel() == null) fields.add("profile.activityLevel");
        if (profile.goal() == null) fields.add("profile.goal");
        return fields;
    }

    private List<String> missingRequestFields(HealthPlanningRequest request) {
        List<String> fields = new ArrayList<>();
        if (request == null || request.peopleCount() == null) fields.add("peopleCount");
        if (request == null || request.availableMinutes() == null) fields.add("availableMinutes");
        return fields;
    }

    private List<String> legacyWarnings(UserHealthProfileRecord profile) {
        return "WEIGHT_GAIN".equals(profile.goal())
                ? List.of("旧目标WEIGHT_GAIN仅兼容映射为MUSCLE_GAIN；用户主动更新后才保存新枚举。") : List.of();
    }

    private String canonicalGoal(String value) {
        if ("MAINTAIN".equals(value)) return "MAINTENANCE";
        if ("WEIGHT_GAIN".equals(value)) return "MUSCLE_GAIN";
        return value;
    }

    private String canonicalActivity(String value) {
        return "EXTREMELY_ACTIVE".equals(value) ? "EXTRA_ACTIVE" : value;
    }

    private String mealFingerprint(RecipePlanResult result) {
        return result.menu().stream().map(item -> item.getName() + ":" + item.getIngredients()).sorted().toList().toString();
    }

    private String workoutFingerprint(WorkoutPlan result) {
        return result.workouts().stream().map(item -> item.type() + ":" + item.durationMinutes() + ":" + item.intensity())
                .toList().toString();
    }

    private List<String> combine(List<String> left, List<String> right) {
        java.util.LinkedHashSet<String> result = new java.util.LinkedHashSet<>(left);
        result.addAll(right);
        return List.copyOf(result);
    }

    private double round(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private record MealOutcome(RecipePlanResult plan, NutritionResult nutrition, List<String> adjustments) {}
    private record WorkoutOutcome(EnergyOutResult energy, WorkoutPlan plan, List<String> adjustments) {}
    private record ActivityOutcome(double calories) {}
}
