package com.example.ilinkbot.service.content;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.db.repository.content.WeeklyPlanRepository;
import com.example.ilinkbot.exception.ContentException;
import com.example.ilinkbot.model.content.dto.GeneratePlanRequest;
import com.example.ilinkbot.model.content.dto.WeeklyPlanResult;
import com.example.ilinkbot.model.health.HealthPlanningRequest;
import com.example.ilinkbot.model.health.HealthPlanningResult;
import com.example.ilinkbot.model.health.Ingredient;
import com.example.ilinkbot.service.health.HealthPlanningService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class WeeklyPlanningService {

    private static final int DAILY_CONTENT_COUNT = 7;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final List<String> DEFAULT_TOPICS = List.of(
            "饮食日记", "菜谱分享", "训练记录", "采购备餐", "营养知识", "健身问答", "一周复盘");

    private final BotUserResolver userResolver;
    private final WeeklyPlanRepository weeklyPlanRepository;
    private final DailyContentPlanRepository dailyContentPlanRepository;
    private final HealthPlanningService healthPlanningService;

    @Transactional
    public WeeklyPlanResult generateWeeklyPlan(GeneratePlanRequest request) {
        if (request == null || !StringUtils.hasText(request.ilinkUserId())
                || !StringUtils.hasText(request.planWeekStart())
                || !StringUtils.hasText(request.uniqueKey())) {
            log.warn("generateWeeklyPlan failed: missing required fields");
            return WeeklyPlanResult.failure("INVALID_REQUEST", "ilinkUserId/planWeekStart/uniqueKey are required");
        }
        long userId = resolveUserId(request.ilinkUserId());
        log.info("generateWeeklyPlan userId={} planWeekStart={} uniqueKey={}", userId,
                request.planWeekStart(), request.uniqueKey());

        var existing = weeklyPlanRepository.findByUniqueKey(userId, request.uniqueKey());
        if (existing.isPresent()) {
            WeeklyPlanRecord record = existing.get();
            log.info("generateWeeklyPlan idempotent hit userId={} uniqueKey={} planId={}",
                    userId, request.uniqueKey(), record.id());
            List<DailyContentPlanRecord> dailies = dailyContentPlanRepository.findByWeeklyPlanId(record.id());
            return WeeklyPlanResult.success(record.id(), record.planWeekStart(),
                    record.dietPlanJson(), record.workoutPlanJson(),
                    parseTopicList(record.topicListJson()), record.shoppingListJson(),
                    record.contentStrategy(), dailies.size(), record.generatedAt().toString(), List.of());
        }

        HealthPlanningResult healthResult = callHealthPlanning(userId, request);
        if (!healthResult.success()) {
            log.warn("generateWeeklyPlan health planning failed userId={} errorCode={} errorMessage={}",
                    userId, healthResult.errorCode(), healthResult.errorMessage());
            return WeeklyPlanResult.failure(healthResult.errorCode(), healthResult.errorMessage());
        }

        String dietPlanJson = buildDietPlanJson(healthResult);
        String workoutPlanJson = buildWorkoutPlanJson(healthResult);
        List<String> topics = generateTopicList(request.planWeekStart());
        // 修复点：使用 FastJSON2 标准序列化，禁止 List.toString() 拼接
        String topicListJson = com.alibaba.fastjson2.JSONArray.toJSONString(topics);
        String shoppingListJson = buildShoppingListJson(healthResult, request);
        String contentStrategy = buildContentStrategy(healthResult);

        WeeklyPlanRecord saved = weeklyPlanRepository.insert(userId, request.planWeekStart(),
                dietPlanJson, workoutPlanJson, topicListJson, shoppingListJson,
                contentStrategy, null, request.uniqueKey());
        log.info("generateWeeklyPlan inserted planId={} userId={}", saved.id(), userId);

        List<DailyContentPlanRecord> dailies = createDailyPlans(saved.id(), request.planWeekStart(), topics);
        log.info("generateWeeklyPlan created {} daily plans for planId={}", dailies.size(), saved.id());

        return WeeklyPlanResult.success(saved.id(), saved.planWeekStart(), dietPlanJson,
                workoutPlanJson, topics, shoppingListJson, contentStrategy,
                dailies.size(), saved.generatedAt().toString(), extractWarnings(healthResult));
    }

    public WeeklyPlanResult getCurrentWeekPlan(String ilinkUserId, String weekStart) {
        if (!StringUtils.hasText(ilinkUserId) || !StringUtils.hasText(weekStart)) {
            return WeeklyPlanResult.failure("INVALID_REQUEST", "ilinkUserId and weekStart are required");
        }
        long userId = resolveUserId(ilinkUserId);
        return weeklyPlanRepository.findCurrentByUser(userId, weekStart)
                .map(record -> {
                    List<DailyContentPlanRecord> dailies = dailyContentPlanRepository
                            .findByWeeklyPlanId(record.id());
                    return WeeklyPlanResult.success(record.id(), record.planWeekStart(),
                            record.dietPlanJson(), record.workoutPlanJson(),
                            parseTopicList(record.topicListJson()), record.shoppingListJson(),
                            record.contentStrategy(), dailies.size(),
                            record.generatedAt().toString(), List.of());
                })
                .orElseGet(() -> WeeklyPlanResult.failure("NOT_FOUND", "no plan found for this week"));
    }

    private long resolveUserId(String ilinkUserId) {
        try {
            return userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (Exception e) {
            throw new ContentException("USER_CONTEXT_REQUIRED", "user resolution failed: " + e.getMessage());
        }
    }

    private HealthPlanningResult callHealthPlanning(long userId, GeneratePlanRequest request) {
        List<Ingredient> ingredients = request.availableIngredients() == null ? List.of()
                : request.availableIngredients().stream()
                        .map(i -> new Ingredient(i.name(), parseQuantity(i.quantity()), i.unit())).toList();
        HealthPlanningRequest hpRequest = new HealthPlanningRequest(
                request.peopleCount(), request.availableMinutes(), request.budget(),
                request.equipment(), request.location(), request.maxIntensity(),
                request.dietaryRestrictions(), null, ingredients, List.of(), false, false, null);
        // 修复点：传原始 iLinkUserId 直传，不传数据库 userId 转字符串
        return healthPlanningService.plan(request.ilinkUserId(), hpRequest);
    }

    private String buildDietPlanJson(HealthPlanningResult result) {
        if (result.mealPlan() == null || !result.mealPlan().success()) return "{}";
        com.alibaba.fastjson2.JSONObject json = new com.alibaba.fastjson2.JSONObject();
        json.put("mealPlan", result.mealPlan().menu().stream()
                .map(item -> {
                    com.alibaba.fastjson2.JSONObject dish = new com.alibaba.fastjson2.JSONObject();
                    dish.put("name", item.getName());
                    dish.put("ingredients", item.getIngredients());
                    return dish;
                }).toList());
        json.put("caloriesMin", result.dinnerCaloriesMin());
        json.put("caloriesMax", result.dinnerCaloriesMax());
        if (result.nutrition() != null) {
            json.put("nutrition", com.alibaba.fastjson2.JSONObject.from(result.nutrition()));
        }
        return json.toJSONString();
    }

    private String buildWorkoutPlanJson(HealthPlanningResult result) {
        if (result.workoutPlan() == null || !result.workoutPlan().success()) return "{}";
        com.alibaba.fastjson2.JSONObject json = new com.alibaba.fastjson2.JSONObject();
        json.put("workouts", result.workoutPlan().workouts().stream()
                .map(item -> {
                    com.alibaba.fastjson2.JSONObject w = new com.alibaba.fastjson2.JSONObject();
                    w.put("type", item.type());
                    w.put("name", item.name());
                    w.put("durationMinutes", item.durationMinutes());
                    w.put("intensity", item.intensity());
                    w.put("calories", item.estimatedCaloriesBurned());
                    return w;
                }).toList());
        json.put("totalCalories", result.workoutPlan().totalEstimatedCalories());
        return json.toJSONString();
    }

    private List<String> generateTopicList(String weekStart) {
        LocalDate start = LocalDate.parse(weekStart, DATE_FMT);
        List<String> topics = new ArrayList<>();
        for (int i = 0; i < DAILY_CONTENT_COUNT; i++) {
            String dayName = start.plusDays(i).getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.CHINESE);
            String base = i < DEFAULT_TOPICS.size() ? DEFAULT_TOPICS.get(i) : "日常分享";
            topics.add(dayName + "·" + base);
        }
        return topics;
    }

    private String buildShoppingListJson(HealthPlanningResult result, GeneratePlanRequest request) {
        com.alibaba.fastjson2.JSONArray items = new com.alibaba.fastjson2.JSONArray();
        if (result.mealPlan() != null && result.mealPlan().success()) {
            result.mealPlan().menu().stream()
                    .flatMap(dish -> dish.getIngredients().stream())
                    .filter(ing -> !isStaple(ing.name()))
                    .forEach(ing -> {
                        com.alibaba.fastjson2.JSONObject item = new com.alibaba.fastjson2.JSONObject();
                        item.put("name", ing.name());
                        item.put("quantity", ing.quantity());
                        item.put("unit", ing.unit());
                        items.add(item);
                    });
        }
        if (items.isEmpty()) return "[]";
        return items.toJSONString();
    }

    private boolean isStaple(String name) {
        if (name == null) return false;
        String n = name.trim();
        return n.equals("盐") || n.equals("糖") || n.equals("生抽") || n.equals("老抽")
                || n.equals("酱油") || n.equals("醋") || n.equals("料酒") || n.equals("蚝油")
                || n.equals("食用油") || n.equals("油") || n.equals("淀粉") || n.equals("胡椒粉")
                || n.equals("花椒") || n.equals("葱") || n.equals("姜") || n.equals("蒜");
    }

    private String buildContentStrategy(HealthPlanningResult result) {
        com.alibaba.fastjson2.JSONObject strategy = new com.alibaba.fastjson2.JSONObject();
        strategy.put("goal", "本周围绕" + (result.profile() != null ? result.profile().goal() : "健康管理") + "目标");
        strategy.put("dietTheme", "均衡营养，控制热量");
        strategy.put("workoutTheme", "循序渐进，坚持运动");
        if (result.adjustments() != null && !result.adjustments().isEmpty()) {
            strategy.put("adjustments", result.adjustments());
        }
        return strategy.toJSONString();
    }

    private List<DailyContentPlanRecord> createDailyPlans(long weeklyPlanId, String weekStart, List<String> topics) {
        LocalDate start = LocalDate.parse(weekStart, DATE_FMT);
        List<DailyContentPlanRecord> results = new ArrayList<>();
        for (int i = 0; i < DAILY_CONTENT_COUNT; i++) {
            LocalDate day = start.plusDays(i);
            String uniqueKey = "daily_" + weeklyPlanId + "_" + day.format(DATE_FMT);
            DailyContentPlanRecord daily = dailyContentPlanRepository.insert(weeklyPlanId,
                    day.format(DATE_FMT), uniqueKey);
            results.add(daily);
        }
        return results;
    }

    private List<String> parseTopicList(String json) {
        try {
            return com.alibaba.fastjson2.JSON.parseArray(json, String.class);
        } catch (Exception e) {
            return List.of();
        }
    }

    private BigDecimal parseQuantity(String value) {
        if (value == null) return BigDecimal.ZERO;
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private List<String> extractWarnings(HealthPlanningResult result) {
        List<String> all = new ArrayList<>();
        if (result.warnings() != null) all.addAll(result.warnings());
        if (result.adjustments() != null) all.addAll(result.adjustments());
        return all;
    }
}
