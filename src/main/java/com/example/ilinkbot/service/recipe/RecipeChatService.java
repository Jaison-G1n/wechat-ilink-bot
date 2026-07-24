package com.example.ilinkbot.service.recipe;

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
import com.example.ilinkbot.model.recipe.PlannedIngredient;
import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.example.ilinkbot.service.grocery.GroceryService;
import com.example.ilinkbot.service.conversation.FollowUpConversationService;
import com.example.ilinkbot.service.nutrition.NutritionService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class RecipeChatService {

    private static final int MAX_ADJUSTMENTS = 2;
    private static final Duration RECENT_PLAN_TTL = Duration.ofMinutes(10);
    private static final Pattern QUANTITY = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*(kg|g|千克|公斤|克|ml|毫升|l|升|个|颗|只|枚)",
            Pattern.CASE_INSENSITIVE);
    private static final Set<String> PANTRY_STAPLES = Set.of(
            "盐", "食盐", "糖", "白糖", "生抽", "老抽", "酱油", "醋", "料酒", "蚝油",
            "食用油", "油", "淀粉", "玉米淀粉", "胡椒粉", "花椒", "葱", "大葱", "姜", "生姜", "蒜", "大蒜");

    private final RecipeRequirementService requirementService;
    private final RecipeService recipeService;
    private final PantryService pantryService;
    private final GroceryService groceryService;
    private final NutritionService nutritionService;
    private final BotUserResolver botUserResolver;
    private final FollowUpConversationService followUpConversationService;
    private final ConcurrentMap<String, RecentDinnerPlan> recentPlans = new ConcurrentHashMap<>();

    public String handle(String ilinkUserId, String message) {
        long startedAt = System.nanoTime();
        log.info("流程=晚餐规划 步骤=开始 输入字符数={}", message == null ? 0 : message.length());
        try {
            String contextualReply = explainRecentIngredientChoice(ilinkUserId, message);
            if (contextualReply != null) {
                log.info("流程=晚餐规划 步骤=回答上下文追问 耗时={}ms", elapsedMillis(startedAt));
                return contextualReply;
            }
            RecentDinnerPlan recent = activeRecentPlan(ilinkUserId);
            UserRecipeRequest request;
            if (recent != null && isDishReplacementRequest(message)) {
                request = replacementRequest(recent, message);
                log.info("流程=晚餐规划 步骤=复用上下文调整菜单 调整类型={}",
                        message.contains("素菜") ? "VEGETABLE" : "MEAT");
            } else {
                request = requirementService.parse(message);
            }
            if (request == null || request.getPeopleCount() == null || request.getPeopleCount() <= 0) {
                log.info("流程=晚餐规划 步骤=等待补充 缺少字段=peopleCount");
                return "还需要补充用餐人数，例如：3个人吃饭。";
            }

            long databaseUserId = botUserResolver.requireDatabaseUserId(ilinkUserId);
            PantryResult pantryResult = pantryService.listByDatabaseUserId(databaseUserId);
            List<PantryItem> recipePantry = recipePantry(request, pantryResult);
            List<Ingredient> available = availableIngredients(request, pantryResult);
            List<String> warnings = new ArrayList<>();
            long exactInlineInventory = request.getPantry() == null ? 0 : request.getPantry().stream()
                    .map(this::parsePantryItem).filter(java.util.Objects::nonNull).count();
            if (request.getPantry() != null && exactInlineInventory < request.getPantry().size()) {
                warnings.add("消息中的部分库存没有明确数量，只用于菜单选择，未从采购数量中直接扣除。");
            }
            boolean nutritionRequested = containsAny(message, "营养", "热量", "卡路里", "kcal", "千卡", "大卡");
            log.info("流程=晚餐规划 步骤=库存准备完成 数据库存项数={} 本轮库存项数={}",
                    pantryResult.items() == null ? 0 : pantryResult.items().size(), recipePantry.size());

            DinnerAttempt selected = null;
            String feedback = null;
            Set<String> fingerprints = new HashSet<>();
            List<String> adjustments = new ArrayList<>();
            for (int attempt = 0; attempt <= MAX_ADJUSTMENTS; attempt++) {
                int attemptNumber = attempt + 1;
                log.info("流程=晚餐规划 步骤=生成菜单 轮次={} 有调整反馈={}", attemptNumber, feedback != null);
                RecipePlanResult plan = recipeService.generate(request, recipePantry, feedback);
                if (!plan.success()) {
                    log.warn("流程=晚餐规划 步骤=菜单生成失败 轮次={} errorCode={}", attemptNumber, plan.errorCode());
                    if (selected != null) {
                        warnings.add("调整未完成，已保留上一版可用菜单。");
                        log.info("流程=晚餐规划 步骤=保留上一版菜单 轮次={}", attemptNumber);
                        break;
                    }
                    return plan.errorMessage();
                }
                String fingerprint = fingerprint(plan);
                if (!fingerprints.add(fingerprint)) {
                    warnings.add("调整后的菜单与上一版相同，已停止继续调整。");
                    log.info("流程=晚餐规划 步骤=停止调整 原因=菜单重复 轮次={}", attemptNumber);
                    break;
                }

                NutritionResult nutrition = calculateNutrition(plan, request.getPeopleCount());
                ShoppingListResult shopping = groceryService.generateShoppingList(requiredIngredients(plan), available);
                GroceryCostResult cost = estimateCost(shopping, request.getBudget());
                selected = new DinnerAttempt(plan, nutrition, shopping, cost, attemptNumber);
                log.info("流程=晚餐规划 步骤=本轮校验完成 轮次={} 营养完整={} 采购成功={} 价格完整={} 预算内={}",
                        attemptNumber, nutrition.calculationComplete(), shopping.success(),
                        cost == null ? null : cost.success(), cost == null ? null : cost.withinBudget());

                List<String> feedbackItems = new ArrayList<>();
                if (cost != null && cost.success() && !cost.withinBudget()) {
                    feedbackItems.add("预计采购价超出预算" + cost.overBudgetAmount() + "元，请替换昂贵食材并保持菜品数量和忌口要求");
                }
                if (nutritionRequested && !nutrition.calculationComplete()) {
                    feedbackItems.add("营养数据不完整，请优先使用常见食材，并将肉类、蔬菜等主要食材统一给出克数");
                }
                if (feedbackItems.isEmpty() || attempt == MAX_ADJUSTMENTS) {
                    break;
                }
                feedback = String.join("；", feedbackItems);
                adjustments.add("第" + attemptNumber + "版未满足校验条件，已要求重新生成菜单");
                log.info("流程=晚餐规划 步骤=触发菜单调整 当前轮次={} 下一轮次={} 原因数={}",
                        attemptNumber, attemptNumber + 1, feedbackItems.size());
            }

            if (selected == null) {
                return "菜单生成失败，请稍后重试。";
            }
            rememberRecentPlan(ilinkUserId, request, recipePantry, selected.plan());
            String reply = format(request, selected, adjustments, warnings);
            String confirmation = followUpConversationService.register(
                    ilinkUserId,
                    FollowUpConversationService.DINNER_RECIPE_INSTRUCTIONS,
                    selected.plan(),
                    "菜单已经安排好了。",
                    List.of(new FollowUpConversationService.Option<>(
                            "GENERATE_RECIPE_INSTRUCTIONS",
                            "生成详细制作步骤",
                            Set.of("要", "要的", "给出菜谱", "制作菜谱", "给我做法", "发做法",
                                    "怎么做", "怎么做的", "给我菜谱", "详细菜谱", "怎么做的给我菜谱"),
                            (ignoredUserId, plan) -> recipeService.generateInstructions(plan)
                    ))
            );
            reply = reply + "\n\n" + confirmation;
            log.info("流程=晚餐规划 步骤=完成 菜品数={} 调整次数={} 输出字符数={} 耗时={}ms",
                    selected.plan().menu().size(), adjustments.size(), reply.length(), elapsedMillis(startedAt));
            return reply;
        } catch (RuntimeException exception) {
            log.warn("流程=晚餐规划 步骤=失败 exceptionType={} 耗时={}ms",
                    exception.getClass().getSimpleName(), elapsedMillis(startedAt));
            log.debug("晚餐规划异常详情", exception);
            return "晚餐规划暂时没有完成，请稍后重试。";
        }
    }

    public boolean supportsContextualRequest(String ilinkUserId, String message) {
        return activeRecentPlan(ilinkUserId) != null
                && (isIngredientChoiceQuestion(message) || isDishReplacementRequest(message));
    }

    private String explainRecentIngredientChoice(String ilinkUserId, String message) {
        if (!StringUtils.hasText(ilinkUserId) || !isIngredientChoiceQuestion(message)) return null;
        RecentDinnerPlan recent = activeRecentPlan(ilinkUserId);
        if (recent == null) return null;

        String ingredient = queriedIngredient(message);
        if (!StringUtils.hasText(ingredient)) {
            return "上一轮菜单来自本地菜谱库，并按人数、忌口、预算和库存匹配。"
                    + "没有被菜单选中的食材仍会保留，规划过程不会扣减库存。";
        }
        if (recent.usedIngredients().contains(ingredient)) {
            return "上一轮菜单其实已经使用了“" + ingredient + "”。菜单是："
                    + String.join("、", recent.menuNames()) + "。规划过程不会扣减库存。";
        }
        if (recent.availableIngredients().contains(ingredient)) {
            return "上一轮已经识别到冰箱里的“" + ingredient + "”，但当前本地菜谱库没有使用它且同时满足"
                    + "菜品数量、忌口和预算要求的启用菜谱，所以选择了："
                    + String.join("、", recent.menuNames()) + "。这只是规划，不会扣减库存。";
        }
        return "上一轮库存中没有识别到“" + ingredient + "”。如果你指的是其他食材，可能是名称输入有误；"
                + "可以直接说“必须使用某食材重新安排菜单”。规划过程不会扣减库存。";
    }

    private RecentDinnerPlan activeRecentPlan(String ilinkUserId) {
        Instant now = Instant.now();
        recentPlans.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
        if (!StringUtils.hasText(ilinkUserId)) return null;
        RecentDinnerPlan recent = recentPlans.get(ilinkUserId);
        return recent != null && recent.expiresAt().isAfter(now) ? recent : null;
    }

    private boolean isDishReplacementRequest(String message) {
        return StringUtils.hasText(message)
                && containsAny(message, "换", "改")
                && containsAny(message, "素菜", "荤菜");
    }

    private UserRecipeRequest replacementRequest(RecentDinnerPlan recent, String message) {
        UserRecipeRequest request = copyRequest(recent.request());
        boolean replaceVegetable = message.contains("素菜");
        List<String> excluded = new ArrayList<>();
        if (request.getExcludedDishNames() != null) excluded.addAll(request.getExcludedDishNames());
        recent.plan().menu().stream()
                .filter(item -> replaceVegetable ? "素菜".equals(item.getType()) : "荤菜".equals(item.getType()))
                .map(MenuItem::getName).filter(StringUtils::hasText).limit(1).forEach(excluded::add);
        request.setExcludedDishNames(excluded.stream().distinct().toList());
        return request;
    }

    private UserRecipeRequest copyRequest(UserRecipeRequest source) {
        UserRecipeRequest copy = new UserRecipeRequest();
        copy.setPeopleCount(source.getPeopleCount());
        copy.setBudget(source.getBudget());
        copy.setTaste(source.getTaste());
        copy.setAvoidFood(source.getAvoidFood());
        copy.setDishRequirement(source.getDishRequirement());
        if (source.getPantry() != null) {
            copy.setPantry(source.getPantry().stream().map(item -> {
                PantryItem value = new PantryItem();
                value.setName(item.getName());
                value.setQuantity(item.getQuantity());
                return value;
            }).toList());
        }
        copy.setExcludedDishNames(source.getExcludedDishNames() == null
                ? List.of() : List.copyOf(source.getExcludedDishNames()));
        return copy;
    }

    private boolean isIngredientChoiceQuestion(String message) {
        return StringUtils.hasText(message)
                && message.contains("为什么")
                && containsAny(message, "没用", "没有用", "不用", "没选", "没有选");
    }

    private String queriedIngredient(String message) {
        for (String marker : List.of("冰箱里的", "冰箱中的", "冰箱里", "冰箱中")) {
            int index = message.lastIndexOf(marker);
            if (index >= 0) return cleanIngredient(message.substring(index + marker.length()));
        }
        for (String marker : List.of("没有使用", "没有用", "没用", "不用", "没有选", "没选")) {
            int index = message.lastIndexOf(marker);
            if (index >= 0) return cleanIngredient(message.substring(index + marker.length()));
        }
        return "";
    }

    private String cleanIngredient(String value) {
        return value.replaceFirst("^(我|我的)", "")
                .replaceAll("[，。；！？?!呢啊呀吗嘛\\s]+$", "").trim();
    }

    private void rememberRecentPlan(String ilinkUserId, UserRecipeRequest request,
            List<PantryItem> pantry, RecipePlanResult plan) {
        if (!StringUtils.hasText(ilinkUserId) || plan == null || plan.menu() == null) return;
        Set<String> available = new HashSet<>();
        if (pantry != null) {
            pantry.stream().filter(item -> item != null && StringUtils.hasText(item.getName()))
                    .map(item -> item.getName().trim()).forEach(available::add);
        }
        Set<String> used = new HashSet<>();
        plan.menu().stream().flatMap(item -> item.getIngredients().stream())
                .filter(item -> StringUtils.hasText(item.name()))
                .map(item -> item.name().trim()).forEach(used::add);
        List<String> menuNames = plan.menu().stream().map(MenuItem::getName)
                .filter(StringUtils::hasText).map(String::trim).toList();
        recentPlans.put(ilinkUserId, new RecentDinnerPlan(
                copyRequest(request), plan, Set.copyOf(available), Set.copyOf(used), List.copyOf(menuNames),
                Instant.now().plus(RECENT_PLAN_TTL)));
    }

    private GroceryCostResult estimateCost(ShoppingListResult shopping, Double budget) {
        if (!shopping.success() || budget == null) return null;
        return groceryService.estimateCost(shopping.shoppingItems(), BigDecimal.valueOf(budget));
    }

    private NutritionResult calculateNutrition(RecipePlanResult plan, int servings) {
        List<NutritionIngredient> ingredients = plan.menu().stream()
                .flatMap(item -> item.getIngredients().stream())
                .filter(ingredient -> !isPantryStaple(ingredient.name()))
                .map(ingredient -> new NutritionIngredient(ingredient.name(), ingredient.quantity(), ingredient.unit()))
                .toList();
        if (ingredients.isEmpty()) {
            return NutritionResult.failure("NUTRITION_UNAVAILABLE", "没有可计算的主要食材");
        }
        return nutritionService.calculate(new NutritionRequest(ingredients, servings));
    }

    private List<Ingredient> requiredIngredients(RecipePlanResult plan) {
        Map<String, Ingredient> combined = new LinkedHashMap<>();
        for (MenuItem item : plan.menu()) {
            for (PlannedIngredient ingredient : item.getIngredients()) {
                if (isPantryStaple(ingredient.name())) continue;
                String key = ingredient.name().trim() + "\u0000" + ingredient.unit().trim().toLowerCase();
                combined.merge(key, new Ingredient(ingredient.name().trim(), ingredient.quantity(), ingredient.unit()),
                        (left, right) -> new Ingredient(left.name(), left.quantity().add(right.quantity()), left.unit()));
            }
        }
        return List.copyOf(combined.values());
    }

    private List<PantryItem> recipePantry(UserRecipeRequest request, PantryResult pantryResult) {
        List<PantryItem> result = new ArrayList<>();
        if (pantryResult.success() && pantryResult.items() != null) {
            for (PantryResult.PantryItem item : pantryResult.items()) {
                PantryItem converted = new PantryItem();
                converted.setName(item.name());
                converted.setQuantity(quantity(item.quantity(), item.unit()));
                result.add(converted);
            }
        }
        if (request.getPantry() != null) result.addAll(request.getPantry());
        return List.copyOf(result);
    }

    private List<Ingredient> availableIngredients(UserRecipeRequest request, PantryResult pantryResult) {
        List<Ingredient> result = new ArrayList<>();
        if (pantryResult.success() && pantryResult.items() != null) {
            pantryResult.items().forEach(item -> result.add(new Ingredient(item.name(), item.quantity(), item.unit())));
        }
        if (request.getPantry() != null) {
            for (PantryItem item : request.getPantry()) {
                Ingredient parsed = parsePantryItem(item);
                if (parsed != null) result.add(parsed);
            }
        }
        return List.copyOf(result);
    }

    private Ingredient parsePantryItem(PantryItem item) {
        if (item == null || !StringUtils.hasText(item.getName()) || !StringUtils.hasText(item.getQuantity())) return null;
        Matcher matcher = QUANTITY.matcher(item.getQuantity().trim());
        if (!matcher.matches()) return null;
        return new Ingredient(item.getName().trim(), new BigDecimal(matcher.group(1)), matcher.group(2));
    }

    private String format(UserRecipeRequest request, DinnerAttempt result,
            List<String> adjustments, List<String> warnings) {
        StringBuilder reply = new StringBuilder();
        reply.append("今晚菜单（").append(request.getPeopleCount()).append("人）\n");
        int index = 1;
        for (MenuItem item : result.plan().menu()) {
            reply.append(index++).append(". ").append(item.getName());
            if (StringUtils.hasText(item.getType())) reply.append("（").append(item.getType()).append("）");
            reply.append("\n   食材：").append(item.getIngredients().stream()
                    .map(ingredient -> ingredient.name() + quantity(ingredient.quantity(), ingredient.unit()))
                    .reduce((left, right) -> left + "、" + right).orElse("未提供"))
                    .append("\n");
        }

        appendShopping(reply, result.shopping(), result.cost(), request.getBudget());
        appendNutrition(reply, result.nutrition());
        if (!adjustments.isEmpty()) reply.append("调整：").append(String.join("；", adjustments)).append("。\n");
        if (!warnings.isEmpty()) reply.append("提示：").append(String.join("；", warnings)).append("\n");
        reply.append("价格和营养均为参考估算；基础调味品与烹调油未计入采购价和主要食材营养。");
        return reply.toString().trim();
    }

    private void appendShopping(StringBuilder reply, ShoppingListResult shopping,
            GroceryCostResult cost, Double budget) {
        reply.append("\n采购清单\n");
        if (!shopping.success()) {
            reply.append("暂时无法生成：").append(shopping.message()).append("\n");
            return;
        }
        if (shopping.shoppingItems().isEmpty()) {
            reply.append("无需额外采购。\n");
        } else {
            List<ShoppingItem> items = cost == null ? shopping.shoppingItems() : cost.shoppingItems();
            for (ShoppingItem item : items) {
                reply.append("- ").append(item.name()).append(" ")
                        .append(quantity(item.quantity(), item.unit()));
                if (item.estimatedPrice() != null) reply.append("，约").append(item.estimatedPrice()).append("元");
                reply.append("\n");
            }
        }
        if (budget == null) {
            reply.append("未提供预算，未进行预算判断。\n");
        } else if (cost == null) {
            reply.append("预算：").append(money(BigDecimal.valueOf(budget))).append("元；当前无法完成估价。\n");
        } else if (cost.success()) {
            reply.append("预计采购合计：").append(cost.estimatedTotal()).append("元 / 预算：")
                    .append(cost.budget()).append("元（")
                    .append(cost.withinBudget() ? "预算内" : "超出" + cost.overBudgetAmount() + "元").append("）\n");
        } else {
            reply.append("已知价格合计：").append(cost.estimatedTotal()).append("元；未能估价：")
                    .append(String.join("、", cost.unknownPriceIngredients())).append("，暂不能判断是否超预算。\n");
        }
    }

    private void appendNutrition(StringBuilder reply, NutritionResult nutrition) {
        reply.append("\n主要食材营养（参考估算）\n");
        if (nutrition.calculationComplete()) {
            reply.append("整餐约 ").append(nutrition.totalCalories()).append(" kcal；人均约 ")
                    .append(nutrition.caloriesPerServing()).append(" kcal")
                    .append("，蛋白质 ").append(nutrition.proteinGramsPerServing()).append("g")
                    .append("，脂肪 ").append(nutrition.fatGramsPerServing()).append("g")
                    .append("，碳水 ").append(nutrition.carbohydrateGramsPerServing()).append("g")
                    .append("，纤维 ").append(nutrition.fiberGramsPerServing()).append("g。\n");
        } else if (nutrition.knownCaloriesSubtotal() != null && nutrition.knownCaloriesSubtotal().signum() > 0) {
            reply.append("已知部分约 ").append(nutrition.knownCaloriesSubtotal()).append(" kcal；未知食材：")
                    .append(String.join("、", nutrition.unknownIngredients())).append("，不能作为整餐总热量。\n");
        } else {
            reply.append("数据不完整：").append(nutrition.errorMessage() == null ? nutrition.errorCode() : nutrition.errorMessage())
                    .append("。\n");
        }
    }

    private String fingerprint(RecipePlanResult plan) {
        return plan.menu().stream().map(item -> item.getName().trim()).sorted()
                .reduce((left, right) -> left + "|" + right).orElse("");
    }

    private boolean isPantryStaple(String name) {
        return StringUtils.hasText(name) && PANTRY_STAPLES.contains(name.trim());
    }

    private boolean containsAny(String text, String... values) {
        if (!StringUtils.hasText(text)) return false;
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }

    private String quantity(BigDecimal value, String unit) {
        return value.stripTrailingZeros().toPlainString() + unit;
    }

    private BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    private record DinnerAttempt(
            RecipePlanResult plan,
            NutritionResult nutrition,
            ShoppingListResult shopping,
            GroceryCostResult cost,
            int attempt
    ) {}

    private record RecentDinnerPlan(
            UserRecipeRequest request,
            RecipePlanResult plan,
            Set<String> availableIngredients,
            Set<String> usedIngredients,
            List<String> menuNames,
            Instant expiresAt
    ) {}
}
