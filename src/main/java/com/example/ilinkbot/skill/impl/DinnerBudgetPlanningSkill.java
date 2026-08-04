package com.example.ilinkbot.skill.impl;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.model.UserHealthProfileRecord;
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
import com.example.ilinkbot.routing.ExpectedInputSchema;
import com.example.ilinkbot.routing.ExpectedInputMatcher;
import com.example.ilinkbot.routing.FieldType;
import com.example.ilinkbot.routing.MissingField;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.grocery.GroceryService;
import com.example.ilinkbot.service.nutrition.NutritionService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.recipe.RecipeRequirementService;
import com.example.ilinkbot.service.recipe.RecipeService;
import com.example.ilinkbot.skill.api.BusinessSkill;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.api.SkillInputSchemaProvider;
import com.example.ilinkbot.skill.api.SkillMetadata;
import com.example.ilinkbot.skill.api.SkillParameterCodec;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 晚餐预算规划。固定顺序：UserHealthProfileService → PantryService → RecipeService →
 * RecipeRequirementService → NutritionService → GroceryService → BudgetValidator。
 * 不在生成菜谱前用 RecipeRequirementService 做模型解析门；最多调整两次，指纹重复停止；
 * 生成方案不扣减库存、不等于已吃/已买。
 */
@Component
public class DinnerBudgetPlanningSkill implements
        BusinessSkill<DinnerBudgetPlanningSkill.DinnerParameters, DinnerBudgetPlanningSkill.DinnerPlanResult>,
        SkillParameterCodec<DinnerBudgetPlanningSkill.DinnerParameters>,
        SkillInputSchemaProvider {

    public static final String CODE = "DINNER_BUDGET_PLANNING";
    private static final int VERSION = 1;
    private static final int MAX_ADJUSTMENTS = 2;
    private static final Pattern PEOPLE = Pattern.compile("(\\d+|[一二两三四五六七八九十]+)\\s*(?:个)?人");
    private static final Pattern BUDGET = Pattern.compile("预算\\s*(\\d+(?:\\.\\d+)?)\\s*(?:元|块)?");
    private static final Set<String> PANTRY_STAPLES = Set.of(
            "盐", "食盐", "糖", "白糖", "生抽", "老抽", "酱油", "醋", "料酒", "蚝油",
            "食用油", "油", "淀粉", "玉米淀粉", "胡椒粉", "花椒", "葱", "大葱", "姜", "生姜", "蒜", "大蒜");

    private final UserHealthProfileService profileService;
    private final PantryService pantryService;
    private final RecipeService recipeService;
    private final RecipeRequirementService requirementService;
    private final NutritionService nutritionService;
    private final GroceryService groceryService;
    private final BudgetValidator budgetValidator;

    public DinnerBudgetPlanningSkill(
            UserHealthProfileService profileService,
            PantryService pantryService,
            RecipeService recipeService,
            RecipeRequirementService requirementService,
            NutritionService nutritionService,
            GroceryService groceryService,
            BudgetValidator budgetValidator
    ) {
        this.profileService = profileService;
        this.pantryService = pantryService;
        this.recipeService = recipeService;
        this.requirementService = requirementService;
        this.nutritionService = nutritionService;
        this.groceryService = groceryService;
        this.budgetValidator = budgetValidator;
    }

    public record DinnerParameters(Integer peopleCount, Double budget, String dietaryRestrictions) {
    }

    public record DinnerPlanResult(
            RecipePlanResult plan,
            NutritionResult nutrition,
            ShoppingListResult shopping,
            GroceryCostResult cost,
            List<String> adjustments,
            List<String> warnings
    ) {
        public DinnerPlanResult {
            adjustments = adjustments == null ? List.of() : List.copyOf(adjustments);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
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
        return new SkillMetadata(CODE, "晚餐预算规划", "按库存与预算生成晚餐方案、采购清单",
                Map.of(
                        "PLAN_DINNER", RiskLevel.GENERATE,
                        "PLAN_DINNER_WITH_BUDGET", RiskLevel.GENERATE,
                        "GENERATE_GROCERY_GAP", RiskLevel.GENERATE));
    }

    @Override
    public SkillResult<DinnerPlanResult> handle(RequestContext context, SkillSession session,
            DinnerParameters parameters) {
        if (parameters.peopleCount() == null || parameters.peopleCount() <= 0) {
            return SkillResult.needsInput(CODE, VERSION, session.actionCode(),
                    List.of(new MissingField("peopleCount", "缺少用餐人数")),
                    "还需要补充用餐人数，例如：3个人吃饭。", context.traceId());
        }
        try {
            return plan(context, session, parameters);
        } catch (RuntimeException exception) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DINNER_PLANNING_FAILED",
                    "晚餐规划暂时没有完成，请稍后重试。", context.traceId());
        }
    }

    private SkillResult<DinnerPlanResult> plan(RequestContext context, SkillSession session,
            DinnerParameters parameters) {
        long userId = context.resolvedDatabaseUserId();
        // 1. UserHealthProfileService：健康档案与忌口
        Optional<UserHealthProfileRecord> profile = profileService.findByUserId(userId);
        String avoidFood = parameters.dietaryRestrictions() != null ? parameters.dietaryRestrictions()
                : profile.map(UserHealthProfileRecord::dietaryRestrictions).orElse(null);
        // 2. PantryService：库存查询
        PantryResult pantryResult = pantryService.listByDatabaseUserId(userId);
        List<PantryItem> recipePantry = recipePantry(pantryResult);
        List<Ingredient> available = availableIngredients(pantryResult);
        // 3. RecipeService：先按类型化参数生成（不在生成前做模型需求解析）
        UserRecipeRequest request = buildRequest(parameters, avoidFood);
        String feedback = null;
        RecipePlanResult selected = null;
        NutritionResult selectedNutrition = null;
        ShoppingListResult selectedShopping = null;
        GroceryCostResult selectedCost = null;
        List<String> adjustments = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Set<String> fingerprints = new HashSet<>();
        for (int attempt = 0; attempt <= MAX_ADJUSTMENTS; attempt++) {
            // 4. RecipeRequirementService：仅做残余需求补全（本地优先，不构成生成门）
            UserRecipeRequest enriched = enrichRequest(request, session, parameters);
            RecipePlanResult candidate = recipeService.generate(enriched, recipePantry, feedback);
            if (!candidate.success()) {
                selected = candidate;
                break;
            }
            String fingerprint = fingerprint(candidate);
            if (!fingerprints.add(fingerprint)) {
                warnings.add("菜单连续重复，已停止调整。");
                selected = candidate;
                break;
            }
            // 5. NutritionService
            NutritionResult nutrition = calculateNutrition(candidate, parameters.peopleCount());
            // 6. GroceryService
            ShoppingListResult shopping = groceryService.generateShoppingList(
                    requiredIngredients(candidate), available);
            GroceryCostResult cost = shopping.success() && parameters.budget() != null
                    ? groceryService.estimateCost(shopping.shoppingItems(), BigDecimal.valueOf(parameters.budget()))
                    : null;
            selected = candidate;
            selectedNutrition = nutrition;
            selectedShopping = shopping;
            selectedCost = cost;
            // 7. BudgetValidator
            BudgetValidator.BudgetValidation validation = budgetValidator.validate(cost, parameters.budget());
            if (validation.withinBudget()) {
                break;
            }
            feedback = validation.feedback();
            if (attempt < MAX_ADJUSTMENTS) {
                adjustments.add("第" + (attempt + 1) + "版超出预算，已按预算调整");
            }
        }
        if (selected == null) {
            return SkillResult.failure(CODE, VERSION, session.actionCode(), "DINNER_PLANNING_FAILED",
                    "菜单生成失败，请稍后重试。", context.traceId());
        }
        DinnerPlanResult result = new DinnerPlanResult(selected, selectedNutrition, selectedShopping,
                selectedCost, adjustments, warnings);
        return SkillResult.success(CODE, VERSION, session.actionCode(), result,
                format(result, session.actionCode()), context.traceId());
    }

    @Override
    public DinnerParameters fromParameters(Map<String, Object> parameters) {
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
        Double budget = number(source.get("budget"));
        if (budget == null) {
            Matcher matcher = BUDGET.matcher(text);
            if (matcher.find()) {
                budget = Double.valueOf(matcher.group(1));
            }
        }
        String dietary = source.get("dietaryRestrictions") == null
                ? null : source.get("dietaryRestrictions").toString();
        return new DinnerParameters(people, budget, dietary);
    }

    @Override
    public List<ExpectedInputSchema> expectedInputs(String actionCode) {
        if ("PLAN_DINNER_WITH_BUDGET".equals(actionCode)) {
            return List.of(
                    new ExpectedInputSchema("peopleCount", FieldType.INTEGER, true, null, null,
                            List.of(), "几个人吃饭？"),
                    new ExpectedInputSchema("budget", FieldType.MONEY, true, "CNY", null,
                            List.of(), "晚餐预算多少？"));
        }
        return List.of(
                new ExpectedInputSchema("peopleCount", FieldType.INTEGER, true, null, null,
                        List.of(), "几个人吃饭？"),
                new ExpectedInputSchema("budget", FieldType.MONEY, false, "CNY", null,
                        List.of(), "晚餐预算多少？"));
    }

    private UserRecipeRequest buildRequest(DinnerParameters parameters, String avoidFood) {
        UserRecipeRequest request = new UserRecipeRequest();
        request.setPeopleCount(parameters.peopleCount());
        request.setBudget(parameters.budget());
        request.setAvoidFood(avoidFood);
        request.setDishRequirement("两荤一素，晚餐");
        return request;
    }

    private UserRecipeRequest enrichRequest(UserRecipeRequest request, SkillSession session,
            DinnerParameters parameters) {
        String text = session.collectedParameters().get("userText") == null
                ? "" : session.collectedParameters().get("userText").toString();
        if (!StringUtils.hasText(text) || !(text.contains("人") || text.contains("预算"))) {
            return request;
        }
        try {
            UserRecipeRequest parsed = requirementService.parse(text);
            if (parsed.getTaste() != null && !StringUtils.hasText(request.getTaste())) {
                request.setTaste(parsed.getTaste());
            }
            if (parsed.getAvoidFood() != null && !StringUtils.hasText(request.getAvoidFood())) {
                request.setAvoidFood(parsed.getAvoidFood());
            }
            if (parsed.getDishRequirement() != null && !StringUtils.hasText(request.getDishRequirement())) {
                request.setDishRequirement(parsed.getDishRequirement());
            }
        } catch (RuntimeException ignored) {
            // 需求补全失败不阻断主流程
        }
        return request;
    }

    private List<PantryItem> recipePantry(PantryResult pantryResult) {
        List<PantryItem> result = new ArrayList<>();
        if (pantryResult.success() && pantryResult.items() != null) {
            for (PantryResult.PantryItem item : pantryResult.items()) {
                PantryItem converted = new PantryItem();
                converted.setName(item.name());
                converted.setQuantity(item.quantity().stripTrailingZeros().toPlainString() + item.unit());
                result.add(converted);
            }
        }
        return List.copyOf(result);
    }

    private List<Ingredient> availableIngredients(PantryResult pantryResult) {
        List<Ingredient> result = new ArrayList<>();
        if (pantryResult.success() && pantryResult.items() != null) {
            pantryResult.items().forEach(item ->
                    result.add(new Ingredient(item.name(), item.quantity(), item.unit())));
        }
        return List.copyOf(result);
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
                if (isPantryStaple(ingredient.name())) {
                    continue;
                }
                String key = ingredient.name().trim() + "\u0000" + ingredient.unit().trim().toLowerCase();
                combined.merge(key,
                        new Ingredient(ingredient.name().trim(), ingredient.quantity(), ingredient.unit()),
                        (left, right) -> new Ingredient(left.name(), left.quantity().add(right.quantity()), left.unit()));
            }
        }
        return List.copyOf(combined.values());
    }

    private boolean isPantryStaple(String name) {
        return StringUtils.hasText(name) && PANTRY_STAPLES.contains(name.trim());
    }

    private String fingerprint(RecipePlanResult plan) {
        return plan.menu().stream().map(item -> item.getName().trim()).sorted()
                .reduce((left, right) -> left + "|" + right).orElse("");
    }

    private String format(DinnerPlanResult result, String actionCode) {
        StringBuilder reply = new StringBuilder();
        if ("GENERATE_GROCERY_GAP".equals(actionCode)) {
            reply.append("采购清单\n");
            appendShopping(reply, result.shopping(), result.cost());
        } else {
            reply.append("今晚菜单\n");
            RecipePlanResult plan = result.plan();
            int index = 1;
            for (MenuItem item : plan.menu()) {
                reply.append(index++).append(". ").append(item.getName());
                if (StringUtils.hasText(item.getType())) {
                    reply.append("（").append(item.getType()).append("）");
                }
                reply.append("\n");
            }
            reply.append("\n采购清单\n");
            appendShopping(reply, result.shopping(), result.cost());
            appendNutrition(reply, result.nutrition());
        }
        if (!result.adjustments().isEmpty()) {
            reply.append("调整：").append(String.join("；", result.adjustments())).append("\n");
        }
        if (!result.warnings().isEmpty()) {
            reply.append("提示：").append(String.join("；", result.warnings())).append("\n");
        }
        reply.append("这只是规划方案，不会扣减库存，也不代表已经吃下或已经购买。");
        return reply.toString().trim();
    }

    private void appendShopping(StringBuilder reply, ShoppingListResult shopping, GroceryCostResult cost) {
        if (shopping == null || !shopping.success()) {
            reply.append("暂时无法生成采购清单。\n");
            return;
        }
        if (shopping.shoppingItems().isEmpty()) {
            reply.append("无需额外采购。\n");
            return;
        }
        List<ShoppingItem> items = cost == null ? shopping.shoppingItems() : cost.shoppingItems();
        for (ShoppingItem item : items) {
            reply.append("- ").append(item.name()).append(" ")
                    .append(item.quantity().stripTrailingZeros().toPlainString()).append(item.unit());
            if (item.estimatedPrice() != null) {
                reply.append("，约").append(item.estimatedPrice()).append("元");
            }
            reply.append("\n");
        }
        if (cost != null && cost.success()) {
            reply.append("预计采购合计约 ").append(cost.estimatedTotal()).append(" 元"
                    + (StringUtils.hasText(String.valueOf(cost.budget())) ? " / 预算 " + cost.budget() + " 元" : "")
                    + (cost.withinBudget() ? "（预算内）" : "（超出预算）") + "\n");
        }
    }

    private void appendNutrition(StringBuilder reply, NutritionResult nutrition) {
        if (nutrition == null || !nutrition.calculationComplete()) {
            reply.append("营养数据不完整，未提供整餐热量。\n");
            return;
        }
        reply.append("主要食材参考营养：整餐约 ").append(nutrition.totalCalories())
                .append(" kcal，人均 ").append(nutrition.caloriesPerServing()).append(" kcal")
                .append("，蛋白质 ").append(nutrition.proteinGramsPerServing()).append("g")
                .append("，脂肪 ").append(nutrition.fatGramsPerServing()).append("g")
                .append("，碳水 ").append(nutrition.carbohydrateGramsPerServing()).append("g")
                .append("，纤维 ").append(nutrition.fiberGramsPerServing()).append("g。\n");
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
}
