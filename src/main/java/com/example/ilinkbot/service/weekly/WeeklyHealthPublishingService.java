package com.example.ilinkbot.service.weekly;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.example.ilinkbot.db.model.UserHealthProfileRecord;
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
import com.example.ilinkbot.model.energy.ActivityLevel;
import com.example.ilinkbot.model.energy.BiologicalSex;
import com.example.ilinkbot.model.energy.EnergyGoal;
import com.example.ilinkbot.model.energy.EnergyInRequest;
import com.example.ilinkbot.model.energy.EnergyInResult;
import com.example.ilinkbot.model.grocery.GroceryCostResult;
import com.example.ilinkbot.model.grocery.Ingredient;
import com.example.ilinkbot.model.grocery.ShoppingItem;
import com.example.ilinkbot.model.grocery.ShoppingListResult;
import com.example.ilinkbot.model.nutrition.NutritionIngredient;
import com.example.ilinkbot.model.nutrition.NutritionRequest;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.recipe.MenuItem;
import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.example.ilinkbot.model.weekly.WeeklyDayPlan;
import com.example.ilinkbot.model.weekly.WeeklyWorkflowResult;
import com.example.ilinkbot.service.blogger.XiaohongshuMcpPublishService;
import com.example.ilinkbot.service.content.DailyContentService;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.service.energy.EnergyInService;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.grocery.GroceryService;
import com.example.ilinkbot.service.nutrition.NutritionService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.recipe.RecipeService;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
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
    private static final int MAX_MENU_ATTEMPTS = 3;
    private static final DateTimeFormatter DATE_TIME_FORMAT = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
    private static final Set<String> NON_MASS_UNITS = Set.of("ml", "l", "毫升", "升");
    private static final Set<String> PANTRY_STAPLES = Set.of(
            "盐", "食盐", "糖", "白糖", "生抽", "老抽", "酱油", "醋", "料酒", "蚝油",
            "食用油", "油", "淀粉", "玉米淀粉", "胡椒粉", "花椒", "葱", "大葱", "姜", "生姜", "蒜", "大蒜");

    private final BotUserResolver userResolver;
    private final UserHealthProfileService profileService;
    private final EnergyInService energyInService;
    private final PantryService pantryService;
    private final RecipeService recipeService;
    private final GroceryService groceryService;
    private final NutritionService nutritionService;
    private final WeeklyPlanRepository weeklyPlanRepository;
    private final WeeklyPublishTaskRepository taskRepository;
    private final DailyContentService dailyContentService;
    private final PublishDraftService publishDraftService;
    private final XiaohongshuMcpPublishService mcpPublishService;
    private final ExecutorService executor;

    public WeeklyHealthPublishingService(BotUserResolver userResolver,
            UserHealthProfileService profileService,
            EnergyInService energyInService,
            PantryService pantryService,
            RecipeService recipeService,
            GroceryService groceryService,
            NutritionService nutritionService,
            WeeklyPlanRepository weeklyPlanRepository,
            WeeklyPublishTaskRepository taskRepository,
            DailyContentService dailyContentService,
            PublishDraftService publishDraftService,
            XiaohongshuMcpPublishService mcpPublishService,
            @Qualifier("weeklyPublishExecutor") ExecutorService executor) {
        this.userResolver = userResolver;
        this.profileService = profileService;
        this.energyInService = energyInService;
        this.pantryService = pantryService;
        this.recipeService = recipeService;
        this.groceryService = groceryService;
        this.nutritionService = nutritionService;
        this.weeklyPlanRepository = weeklyPlanRepository;
        this.taskRepository = taskRepository;
        this.dailyContentService = dailyContentService;
        this.publishDraftService = publishDraftService;
        this.mcpPublishService = mcpPublishService;
        this.executor = executor;
    }

    /** 生成七天菜单并保存待确认任务，不创建草稿也不发布。 */
    @Transactional
    public WeeklyWorkflowResult prepare(String ilinkUserId, Integer peopleCount, BigDecimal budget,
            String dietaryRestrictions, String weekStart, String publishTime) {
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
            return WeeklyWorkflowResult.failure("PREPARE", "WEEK_START_MUST_BE_MONDAY", "weekStart 必须是周一", List.of("weekStart"));
        }
        if (StringUtils.hasText(publishTime) && !validTime(publishTime)) {
            return WeeklyWorkflowResult.failure("PREPARE", "INVALID_PUBLISH_TIME", "发布时间必须是 HH:mm", List.of("publishTime"));
        }

        UserHealthProfileRecord profile = profileService.findByUserId(userId).orElse(null);
        if (profile == null) {
            return WeeklyWorkflowResult.failure("PREPARE", "HEALTH_PROFILE_REQUIRED", "请先完善健康档案", List.of("healthProfile"));
        }
        List<String> profileMissing = profileMissing(profile);
        if (!profileMissing.isEmpty()) {
            return WeeklyWorkflowResult.failure("PREPARE", "INCOMPLETE_HEALTH_PROFILE", "健康档案信息不完整", profileMissing);
        }
        EnergyInResult energy;
        try {
            energy = energyInService.calculate(toEnergyRequest(profile));
        } catch (RuntimeException exception) {
            return WeeklyWorkflowResult.failure("PREPARE", "ENERGY_PROFILE_INVALID", "健康档案无法计算每日能量目标", List.of());
        }
        if (!energy.success()) {
            return WeeklyWorkflowResult.failure("PREPARE", energy.errorCode(), energy.errorMessage(), energy.missingFields());
        }

        String uniqueKey = "wechat_weekly_health_" + userId + "_" + start;
        OptionalPlan existing = existingPlan(userId, uniqueKey);
        if (existing.task() != null && !"FAILED".equals(existing.task().status())) {
            return resultFrom(existing.plan(), existing.task(), energy.targetIntakeKcal(), budget, List.of());
        }
        if (existing.task() != null && "FAILED".equals(existing.task().status())) {
            uniqueKey = uniqueKey + "_retry_" + System.currentTimeMillis();
        }

        List<PantryItem> pantry = pantry(userId);
        List<WeeklyDayPlan> dayPlans = null;
        GroceryCostResult groceryCost = null;
        String feedback = null;
        List<String> warnings = new ArrayList<>();
        for (int attempt = 0; attempt < MAX_MENU_ATTEMPTS; attempt++) {
            List<WeeklyDayPlan> candidates = new ArrayList<>();
            // Keep every dish generated earlier in this week. Replacing this set after
            // each day only excluded yesterday's menu, so Day 1/3/5 and Day 2/4/6
            // could be generated as the same two menus in a loop.
            Set<String> excluded = new LinkedHashSet<>();
            for (int day = 0; day < DAYS; day++) {
                UserRecipeRequest request = recipeRequest(peopleCount, budget, dietaryRestrictions,
                        energy.targetIntakeKcal(), excluded);
                RecipePlanResult recipe = recipeService.generate(request, pantry, feedback);
                if (!recipe.success() || recipe.menu().isEmpty()) {
                    return WeeklyWorkflowResult.failure("PREPARE", recipe.errorCode(), recipe.errorMessage(), List.of());
                }
                candidates.add(new WeeklyDayPlan(start.plusDays(day), recipe.menu(),
                        nutrition(recipe, peopleCount), null));
                recipe.menu().stream()
                        .map(MenuItem::getName)
                        .filter(StringUtils::hasText)
                        .forEach(excluded::add);
            }
            List<Ingredient> required = candidates.stream().flatMap(day -> day.menu().stream())
                    .flatMap(item -> item.getIngredients().stream())
                    .map(item -> new Ingredient(item.name(), item.quantity(), item.unit())).toList();
            // 采购是整周维度，先合并同名食材，避免每天分别扣减同一份库存。
            required = aggregateIngredients(required);
            ShoppingListResult shopping = groceryService.generateShoppingList(required, groceryIngredients(pantry));
            if (!shopping.success()) return WeeklyWorkflowResult.failure("PREPARE", "GROCERY_LIST_FAILED", shopping.message(), List.of());
            groceryCost = groceryService.estimateCost(shopping.shoppingItems(), budget);
            if (!groceryCost.success()) {
                return WeeklyWorkflowResult.failure("PREPARE", "GROCERY_PRICE_INCOMPLETE",
                        groceryCost.message(), groceryCost.unknownPriceIngredients());
            }
            if (!groceryCost.withinBudget()) {
                feedback = "本周采购预计 " + groceryCost.estimatedTotal() + " 元，超过预算 " + budget
                        + " 元，请更换更便宜的菜并减少采购量";
                warnings.add(feedback);
                continue;
            }
            List<WeeklyDayPlan> complete = new ArrayList<>();
            for (WeeklyDayPlan day : candidates) {
                NutritionResult nutrition = day.nutrition();
                if (nutrition == null || !nutrition.calculationComplete()) {
                    return WeeklyWorkflowResult.failure("PREPARE", "NUTRITION_INCOMPLETE",
                            "菜单中存在无法按克数计算的食材，请重新生成带克数菜单", List.of());
                }
                complete.add(new WeeklyDayPlan(day.date(), day.menu(), nutrition, nutrition.totalCalories()));
            }
            dayPlans = complete;
            break;
        }
        if (dayPlans == null || groceryCost == null || !groceryCost.withinBudget()) {
            return WeeklyWorkflowResult.failure("PREPARE", "BUDGET_NOT_SATISFIED",
                    "连续三次调整后仍未生成预算内菜单，请提高预算或放宽口味限制", List.of());
        }

        WeeklyPlanRecord plan = weeklyPlanRepository.insert(userId, start.toString(),
                dietJson(dayPlans, energy.targetIntakeKcal()), "{}", topics(start),
                shoppingJson(groceryCost.shoppingItems()), strategyJson(energy.targetIntakeKcal(), budget, publishTime),
                null, uniqueKey);
        WeeklyPublishTaskRecord task;
        try {
            task = taskRepository.insert(userId, plan.id(), publishTime == null ? "" : publishTime,
                    TIMEZONE, uniqueKey);
        } catch (DuplicateKeyException exception) {
            task = taskRepository.findByPlanIdAndUserId(plan.id(), userId).orElseThrow();
        }
        log.info("流程=周计划 步骤=菜单准备完成 userId={} planId={} taskId={} days={} budget={} total={}",
                userId, plan.id(), task.id(), DAYS, budget, groceryCost.estimatedTotal());
        return resultFrom(plan, task, energy.targetIntakeKcal(), budget, dayPlans,
                groceryCost.estimatedTotal(), groceryCost.withinBudget());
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
                    "小红书定时发布需要距离现在至少1小时且不超过14天", List.of("publishTime"));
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
        return resultFrom(plan, task, null, null, List.of(), null, false);
    }

    private void runPublishTask(String ilinkUserId, long taskId, String publishTime) {
        WeeklyPublishTaskRecord task = taskRepository.findByIdAndUserId(taskId,
                userResolver.requireDatabaseUserId(ilinkUserId)).orElse(null);
        if (task == null) return;
        try {
            LocalDate start = LocalDate.parse(weeklyPlanRepository
                    .findByIdAndUserId(task.weeklyPlanId(), userResolver.requireDatabaseUserId(ilinkUserId))
                    .orElseThrow().planWeekStart());
            for (int day = 0; day < DAYS; day++) {
                String planDate = start.plusDays(day).toString();
                DailyContentResult content = dailyContentService.generateDailyContent(new GenerateContentRequest(
                        ilinkUserId, task.weeklyPlanId(), planDate, ContentCategory.DIARY,
                        "wechat_weekly_content_" + task.weeklyPlanId() + "_" + planDate));
                if (!content.success()) throw new IllegalStateException("daily content failed: " + content.errorCode());
                DraftResult draft = dailyContentService.createDraftFromDailyContent(ilinkUserId, content.planId());
                draft = waitForMedia(ilinkUserId, draft);
                if (draft.mediaItems() == null || draft.mediaItems().isEmpty()) {
                    throw new IllegalStateException("daily draft media not ready id=" + draft.draftId());
                }
                if ("PUBLISHED".equals(draft.status())) {
                    log.info("流程=周计划 步骤=跳过已发布草稿 draftId={}", draft.draftId());
                    continue;
                }
                DraftResult submitted = publishDraftService.submitDraft(ilinkUserId, draft.draftId());
                if (!submitted.success()) throw new IllegalStateException("draft validation failed id=" + draft.draftId());
                DraftResult approved = publishDraftService.approve(ilinkUserId, draft.draftId(),
                        new DraftApproveRequest(true, "用户已确认周计划自动发布"));
                if (!approved.success()) throw new IllegalStateException("draft approval failed id=" + draft.draftId());
                String scheduleAt = scheduleAt(planDate, publishTime);
                var published = mcpPublishService.publish(ilinkUserId, draft.draftId(),
                        new XiaohongshuPublishOptions(null, true, scheduleAt, List.of()));
                if (!published.success()) throw new IllegalStateException("MCP publish failed: " + published.errorCode());
            }
            taskRepository.updateStatus(taskId, "SCHEDULED", "");
            log.info("流程=周计划 步骤=七日定时发布完成 taskId={} planId={}", taskId, task.weeklyPlanId());
        } catch (Exception exception) {
            taskRepository.updateStatus(taskId, "FAILED", safeError(exception));
            log.error("流程=周计划 步骤=后台发布失败 taskId={} planId={}", taskId, task.weeklyPlanId(), exception);
        }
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

    private WeeklyWorkflowResult resultFrom(WeeklyPlanRecord plan, WeeklyPublishTaskRecord task,
            BigDecimal target, BigDecimal budget, List<WeeklyDayPlan> generatedDays) {
        return resultFrom(plan, task, target, budget, generatedDays, null, false);
    }

    private WeeklyWorkflowResult resultFrom(WeeklyPlanRecord plan, WeeklyPublishTaskRecord task,
            BigDecimal target, BigDecimal budget, List<WeeklyDayPlan> generatedDays,
            BigDecimal estimatedTotal, boolean withinBudget) {
        if (plan == null || task == null) return WeeklyWorkflowResult.failure("STATUS", "WEEKLY_TASK_NOT_FOUND", "周计划不存在", List.of());
        List<WeeklyWorkflowResult.WeeklyDaySummary> days = generatedDays.isEmpty()
                ? List.of() : generatedDays.stream().map(day -> new WeeklyWorkflowResult.WeeklyDaySummary(
                        day.date().toString(), day.menu().stream().map(MenuItem::getName).toList(), day.calories())).toList();
        return new WeeklyWorkflowResult(true, "WEEKLY_PLAN", task.status(), task.id(), plan.id(),
                plan.planWeekStart(), target, estimatedTotal, budget, withinBudget, DAYS, days, List.of(), List.of(), null,
                task.status().equals("AWAITING_CONFIRMATION") ? "周计划已生成，等待用户确认" : null);
    }

    private UserRecipeRequest recipeRequest(int peopleCount, BigDecimal budget, String restrictions,
            BigDecimal target, Set<String> excluded) {
        UserRecipeRequest request = new UserRecipeRequest();
        request.setPeopleCount(peopleCount);
        request.setBudget(budget.doubleValue());
        request.setAvoidFood(restrictions);
        request.setDishRequirement("两荤一素；所有食材必须给出克数或毫升；目标每日约 " + target + " kcal");
        request.setExcludedDishNames(new ArrayList<>(excluded));
        return request;
    }

    private NutritionResult nutrition(RecipePlanResult recipe, int servings) {
        List<NutritionIngredient> ingredients = recipe.menu().stream().flatMap(item -> item.getIngredients().stream())
                .filter(item -> item != null && item.quantity() != null
                        && !PANTRY_STAPLES.contains(item.name().trim())
                        && !NON_MASS_UNITS.contains(normalizeUnit(item.unit())))
                .map(item -> new NutritionIngredient(item.name(), item.quantity(), normalizeUnit(item.unit())))
                .toList();
        return nutritionService.calculate(new NutritionRequest(ingredients, servings));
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

    private List<Ingredient> groceryIngredients(List<PantryItem> pantry) {
        return pantry.stream().map(item -> {
            String value = item.getQuantity() == null ? "0g" : item.getQuantity().trim();
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("^([0-9]+(?:\\.[0-9]+)?)(.*)$").matcher(value);
            if (!matcher.matches()) return new Ingredient(item.getName(), BigDecimal.ZERO, "g");
            String unit = matcher.group(2).isBlank() ? "g" : matcher.group(2);
            return new Ingredient(item.getName(), new BigDecimal(matcher.group(1)), normalizeUnit(unit));
        }).toList();
    }

    /** 将同名、同计量类型的食材合并为整周总量；kg 统一换算为 g 便于采购估价。 */
    private List<Ingredient> aggregateIngredients(List<Ingredient> ingredients) {
        Map<String, Ingredient> grouped = new LinkedHashMap<>();
        for (Ingredient ingredient : ingredients) {
            if (ingredient == null || !StringUtils.hasText(ingredient.name())
                    || ingredient.quantity() == null || !StringUtils.hasText(ingredient.unit())) {
                continue;
            }
            String unit = normalizeUnit(ingredient.unit());
            BigDecimal quantity = ingredient.quantity();
            if ("kg".equals(unit)) {
                quantity = quantity.multiply(BigDecimal.valueOf(1000));
                unit = "g";
            }
            String name = ingredient.name().trim();
            String key = name.toLowerCase(Locale.ROOT) + "\u0000" + unit;
            Ingredient previous = grouped.get(key);
            grouped.put(key, previous == null
                    ? new Ingredient(name, quantity, unit)
                    : new Ingredient(name, previous.quantity().add(quantity), unit));
        }
        return List.copyOf(grouped.values());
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

    private String shoppingJson(List<ShoppingItem> items) {
        return JSONArray.toJSONString(items == null ? List.of() : items);
    }

    private String topics(LocalDate start) {
        JSONArray values = new JSONArray();
        for (int i = 0; i < DAYS; i++) values.add("健康饮食记录 " + start.plusDays(i));
        return values.toJSONString();
    }

    private String strategyJson(BigDecimal target, BigDecimal budget, String publishTime) {
        JSONObject value = new JSONObject();
        value.put("source", "weekly_health_workflow");
        value.put("targetDailyCalories", target);
        value.put("budget", budget);
        value.put("publishTime", publishTime == null ? "" : publishTime);
        value.put("timezone", TIMEZONE);
        return value.toJSONString();
    }

    private EnergyInRequest toEnergyRequest(UserHealthProfileRecord profile) {
        return new EnergyInRequest(BiologicalSex.valueOf(profile.gender()), BigDecimal.valueOf(profile.age()),
                BigDecimal.valueOf(profile.heightCm()), BigDecimal.valueOf(profile.weightKg()),
                ActivityLevel.valueOf(canonicalActivity(profile.activityLevel())),
                EnergyGoal.valueOf(canonicalGoal(profile.goal())));
    }

    private List<String> profileMissing(UserHealthProfileRecord profile) {
        List<String> fields = new ArrayList<>();
        if (!StringUtils.hasText(profile.gender())) fields.add("profile.gender");
        if (profile.age() == null) fields.add("profile.age");
        if (profile.heightCm() == null) fields.add("profile.heightCm");
        if (profile.weightKg() == null) fields.add("profile.weightKg");
        if (!StringUtils.hasText(profile.activityLevel())) fields.add("profile.activityLevel");
        if (!StringUtils.hasText(profile.goal())) fields.add("profile.goal");
        return fields;
    }

    private String canonicalGoal(String value) {
        return "MAINTAIN".equals(value) ? "MAINTENANCE" : "WEIGHT_GAIN".equals(value) ? "MUSCLE_GAIN" : value;
    }

    private String canonicalActivity(String value) {
        return "EXTREMELY_ACTIVE".equals(value) ? "EXTRA_ACTIVE" : value;
    }

    private String normalizeUnit(String value) {
        if (value == null) return "";
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "g", "克" -> "g";
            case "kg", "千克", "公斤" -> "kg";
            case "ml", "毫升" -> "ml";
            case "l", "升" -> "l";
            default -> value.trim();
        };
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
