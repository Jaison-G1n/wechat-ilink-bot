package com.example.ilinkbot.service.recipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.grocery.GroceryCostResult;
import com.example.ilinkbot.model.grocery.ShoppingItem;
import com.example.ilinkbot.model.grocery.ShoppingListResult;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.recipe.MenuItem;
import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.recipe.PlannedIngredient;
import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.example.ilinkbot.context.EphemeralContextStore;
import com.example.ilinkbot.db.repository.EphemeralContextRepository;
import com.example.ilinkbot.service.conversation.FollowUpActionHandler;
import com.example.ilinkbot.service.conversation.RecipeInstructionsFollowUpHandler;
import com.example.ilinkbot.service.grocery.GroceryService;
import com.example.ilinkbot.service.conversation.FollowUpConversationService;
import com.example.ilinkbot.service.nutrition.NutritionService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

class RecipeChatServiceTests {

    @TempDir
    Path tempDir;

    private RecipeRequirementService requirementService;
    private RecipeService recipeService;
    private PantryService pantryService;
    private GroceryService groceryService;
    private NutritionService nutritionService;
    private BotUserResolver botUserResolver;
    private FollowUpConversationService followUpConversationService;
    private RecipeChatService service;

    @BeforeEach
    void setUp() {
        requirementService = mock(RecipeRequirementService.class);
        recipeService = mock(RecipeService.class);
        pantryService = mock(PantryService.class);
        groceryService = mock(GroceryService.class);
        nutritionService = mock(NutritionService.class);
        botUserResolver = mock(BotUserResolver.class);
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "recipe-chat.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        var mapper = SkillRuntimeTestSupport.mapper();
        EphemeralContextStore store = new EphemeralContextStore(
                new EphemeralContextRepository(SkillRuntimeTestSupport.jdbc(dataSource)), mapper);
        FollowUpActionHandler handler = new RecipeInstructionsFollowUpHandler(recipeService, mapper);
        followUpConversationService = new FollowUpConversationService(
                store, mapper, List.of(handler), Duration.ofMinutes(10), Clock.systemUTC());
        service = new RecipeChatService(requirementService, recipeService, pantryService,
                groceryService, nutritionService, botUserResolver, followUpConversationService);
        when(botUserResolver.requireDatabaseUserId("wx-user")).thenReturn(1L);
        when(pantryService.listByDatabaseUserId(1L)).thenReturn(PantryResult.list(List.of()));
    }

    @Test
    void formatsMenuShoppingBudgetAndNutritionWithoutLeakingJavaToString() {
        UserRecipeRequest request = request(100);
        RecipePlanResult plan = plan("鸡胸肉西兰花", "鸡胸肉", "600");
        ShoppingItem chicken = ShoppingItem.unpriced("鸡胸肉", new BigDecimal("600"), "g")
                .withEstimatedPrice(new BigDecimal("13.20"),
                        new com.example.ilinkbot.model.grocery.GroceryPriceQuote(
                                new BigDecimal("22"), "千克",
                                com.example.ilinkbot.model.grocery.GroceryPriceQuote.PriceSource.LOCAL_PRICE_TABLE,
                                "HIGH"));
        ShoppingListResult shopping = ShoppingListResult.success(List.of(chicken), List.of());
        when(requirementService.parse(any())).thenReturn(request);
        when(recipeService.generate(any(), any(), any())).thenReturn(plan);
        when(nutritionService.calculate(any())).thenReturn(completeNutrition());
        when(groceryService.generateShoppingList(any(), any())).thenReturn(shopping);
        when(groceryService.estimateCost(any(), any())).thenReturn(
                GroceryCostResult.success(new BigDecimal("13.20"), new BigDecimal("100.00"), List.of(chicken)));

        String reply = service.handle("wx-user", "三个人吃饭，预算100元，安排两荤一素并给营养数据");

        assertThat(reply).contains("今晚菜单（3人）", "鸡胸肉西兰花", "采购清单",
                "预计采购合计：13.20元", "主要食材营养", "人均约 200.00 kcal");
        assertThat(reply).doesNotContain("MenuItem(", "PlannedIngredient[", "price=");
        verify(recipeService).generate(any(), any(), org.mockito.ArgumentMatchers.isNull());
    }

    @Test
    void overBudgetResultFeedsBackIntoRecipeAndRunsAnotherRound() {
        UserRecipeRequest request = request(100);
        RecipePlanResult expensive = plan("黑椒牛肉", "牛肉", "1500");
        RecipePlanResult affordable = plan("番茄鸡胸肉", "鸡胸肉", "600");
        ShoppingItem item = ShoppingItem.unpriced("肉类", BigDecimal.ONE, "g");
        ShoppingListResult shopping = ShoppingListResult.success(List.of(item), List.of());
        when(requirementService.parse(any())).thenReturn(request);
        when(recipeService.generate(any(), any(), any())).thenReturn(expensive, affordable);
        when(nutritionService.calculate(any())).thenReturn(completeNutrition());
        when(groceryService.generateShoppingList(any(), any())).thenReturn(shopping);
        when(groceryService.estimateCost(any(), any())).thenReturn(
                GroceryCostResult.success(new BigDecimal("130"), new BigDecimal("100"), List.of(item)),
                GroceryCostResult.success(new BigDecimal("45"), new BigDecimal("100"), List.of(item)));

        String reply = service.handle("wx-user", "三个人吃饭，预算100元，超预算就换便宜的菜");

        ArgumentCaptor<String> feedback = ArgumentCaptor.forClass(String.class);
        verify(recipeService, times(2)).generate(any(), any(), feedback.capture());
        assertThat(feedback.getAllValues().get(0)).isNull();
        assertThat(feedback.getAllValues().get(1)).contains("超出预算30元");
        assertThat(reply).contains("番茄鸡胸肉", "预计采购合计：45元", "调整：第1版未满足校验条件");
        assertThat(reply).doesNotContain("黑椒牛肉", "MenuItem(");
    }

    @Test
    void failedAdjustmentKeepsTheLastUsablePlan() {
        UserRecipeRequest request = request(100);
        RecipePlanResult usable = plan("番茄炒蛋", "鸡蛋", "300");
        ShoppingItem item = ShoppingItem.unpriced("鸡蛋", new BigDecimal("300"), "g");
        when(requirementService.parse(any())).thenReturn(request);
        when(recipeService.generate(any(), any(), any())).thenReturn(
                usable, RecipePlanResult.failure("RECIPE_MODEL_ERROR", "菜单生成失败"));
        when(nutritionService.calculate(any())).thenReturn(
                NutritionResult.partial(new BigDecimal("400"), 3, List.of(), List.of("猪肉"), List.of()));
        when(groceryService.generateShoppingList(any(), any()))
                .thenReturn(ShoppingListResult.success(List.of(item), List.of()));
        when(groceryService.estimateCost(any(), any())).thenReturn(
                GroceryCostResult.success(new BigDecimal("20"), new BigDecimal("100"), List.of(item)));

        String reply = service.handle("wx-user", "三个人吃饭，预算100元，安排两荤一素并给营养数据");

        assertThat(reply).contains("番茄炒蛋", "调整未完成，已保留上一版可用菜单");
        assertThat(reply).doesNotContain("菜单生成失败");
        verify(recipeService, times(2)).generate(any(), any(), any());
    }

    @Test
    void explainsWhyARecentPantryIngredientWasNotSelectedWithoutAskingForPeopleAgain() {
        UserRecipeRequest request = request(100);
        PantryItem lambHead = new PantryItem();
        lambHead.setName("羊头");
        request.setPantry(List.of(lambHead));
        RecipePlanResult plan = plan("番茄炒蛋", "鸡蛋", "300");
        when(requirementService.parse(any())).thenReturn(request);
        when(recipeService.generate(any(), any(), any())).thenReturn(plan);
        when(nutritionService.calculate(any())).thenReturn(completeNutrition());
        when(groceryService.generateShoppingList(any(), any()))
                .thenReturn(ShoppingListResult.success(List.of(), List.of()));
        when(groceryService.estimateCost(any(), any())).thenReturn(
                GroceryCostResult.success(BigDecimal.ZERO, new BigDecimal("100"), List.of()));

        service.handle("wx-user", "今晚三个人吃饭，预算100元，冰箱里有羊头，安排两荤一素");
        String reply = service.handle("wx-user", "为什么没用我冰箱里的羊头");

        assertThat(reply).contains("羊头", "本地菜谱库", "不会扣减库存");
        assertThat(reply).doesNotContain("补充用餐人数");
        verify(requirementService, times(1)).parse(any());
    }

    @Test
    void generatesCookingInstructionsOnlyAfterUserConfirmation() {
        UserRecipeRequest request = request(100);
        RecipePlanResult plan = plan("番茄炒蛋", "鸡蛋", "300");
        when(requirementService.parse(any())).thenReturn(request);
        when(recipeService.generate(any(), any(), any())).thenReturn(plan);
        when(recipeService.generateInstructions(plan)).thenReturn("番茄炒蛋制作步骤：先炒鸡蛋，再炒番茄并混合。");
        when(nutritionService.calculate(any())).thenReturn(completeNutrition());
        when(groceryService.generateShoppingList(any(), any()))
                .thenReturn(ShoppingListResult.success(List.of(), List.of()));
        when(groceryService.estimateCost(any(), any())).thenReturn(
                GroceryCostResult.success(BigDecimal.ZERO, new BigDecimal("100"), List.of()));

        String menuReply = service.handle("wx-user", "今晚三个人吃饭，预算100元，安排两荤一素");

        assertThat(menuReply).contains("要我帮你生成详细制作步骤吗？");
        verify(recipeService, never()).generateInstructions(any());

        String instructions = followUpConversationService.handle("wx-user", "怎么做的给我菜谱").orElseThrow();

        assertThat(instructions).contains("番茄炒蛋制作步骤");
        verify(recipeService).generateInstructions(plan);
    }

    @Test
    void changingOneVegetableReusesTheRecentDinnerRequirements() {
        UserRecipeRequest request = request(100);
        RecipePlanResult initial = menuPlan("番茄炒蛋", "白菜炒肉", "清炒白菜");
        RecipePlanResult adjusted = menuPlan("番茄炒蛋", "白菜炒肉", "家常豆腐");
        when(requirementService.parse(any())).thenReturn(request);
        when(recipeService.generate(any(), any(), any())).thenReturn(initial, adjusted);
        when(nutritionService.calculate(any())).thenReturn(completeNutrition());
        when(groceryService.generateShoppingList(any(), any()))
                .thenReturn(ShoppingListResult.success(List.of(), List.of()));
        when(groceryService.estimateCost(any(), any())).thenReturn(
                GroceryCostResult.success(BigDecimal.ZERO, new BigDecimal("100"), List.of()));

        service.handle("wx-user", "今晚三个人吃饭，预算100元，不吃辣，安排两荤一素");
        String reply = service.handle("wx-user", "换一道素菜");

        ArgumentCaptor<UserRecipeRequest> requests = ArgumentCaptor.forClass(UserRecipeRequest.class);
        verify(recipeService, times(2)).generate(requests.capture(), any(), any());
        UserRecipeRequest adjustedRequest = requests.getAllValues().get(1);
        assertThat(adjustedRequest.getPeopleCount()).isEqualTo(3);
        assertThat(adjustedRequest.getBudget()).isEqualTo(100);
        assertThat(adjustedRequest.getAvoidFood()).isEqualTo("不吃辣");
        assertThat(adjustedRequest.getExcludedDishNames()).containsExactly("清炒白菜");
        assertThat(reply).contains("家常豆腐");
        verify(requirementService, times(1)).parse(any());
    }

    @Test
    void missingPeopleAsksForRequiredInformationBeforeCallingOtherServices() {
        when(requirementService.parse(any())).thenReturn(new UserRecipeRequest());

        String reply = service.handle("wx-user", "帮我安排菜单");

        assertThat(reply).contains("补充用餐人数");
        verify(botUserResolver, never()).requireDatabaseUserId(any(String.class));
        verify(recipeService, never()).generate(any(), any(), any());
        verify(pantryService, never()).listByDatabaseUserId(anyLong());
    }

    private UserRecipeRequest request(double budget) {
        UserRecipeRequest request = new UserRecipeRequest();
        request.setPeopleCount(3);
        request.setBudget(budget);
        request.setAvoidFood("不吃辣");
        request.setDishRequirement("两荤一素");
        return request;
    }

    private RecipePlanResult plan(String dishName, String ingredientName, String grams) {
        MenuItem item = new MenuItem();
        item.setName(dishName);
        item.setType("荤菜");
        item.setIngredients(List.of(new PlannedIngredient(ingredientName, new BigDecimal(grams), "g"),
                new PlannedIngredient("食用油", new BigDecimal("15"), "ml")));
        return RecipePlanResult.success(List.of(item), List.of());
    }

    private RecipePlanResult menuPlan(String meatOne, String meatTwo, String vegetable) {
        return RecipePlanResult.success(List.of(
                menuItem(meatOne, "荤菜"), menuItem(meatTwo, "荤菜"), menuItem(vegetable, "素菜")), List.of());
    }

    private MenuItem menuItem(String name, String type) {
        MenuItem item = new MenuItem();
        item.setName(name);
        item.setType(type);
        item.setIngredients(List.of(new PlannedIngredient("鸡蛋", new BigDecimal("100"), "g")));
        return item;
    }

    private NutritionResult completeNutrition() {
        return NutritionResult.success(new BigDecimal("600"), new BigDecimal("90"),
                new BigDecimal("30"), new BigDecimal("60"), new BigDecimal("15"), 3, List.of());
    }
}
