package com.example.ilinkbot.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.ContextAssembler;
import com.example.ilinkbot.context.ConversationIdResolver;
import com.example.ilinkbot.context.ConversationRuntimeContext;
import com.example.ilinkbot.context.ConversationSummaryService;
import com.example.ilinkbot.context.RequestContextFactory;
import com.example.ilinkbot.context.RuntimeContextStore;
import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.db.repository.skill.ConversationRuntimeContextRepository;
import com.example.ilinkbot.db.repository.skill.ConversationSummaryRepository;
import com.example.ilinkbot.db.repository.skill.SkillConfirmationRepository;
import com.example.ilinkbot.db.repository.skill.SkillExecutionAuditRepository;
import com.example.ilinkbot.db.repository.skill.SkillIdempotencyRepository;
import com.example.ilinkbot.db.repository.skill.SkillSessionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.ilinkbot.model.grocery.GroceryCostResult;
import com.example.ilinkbot.model.grocery.ShoppingItem;
import com.example.ilinkbot.model.grocery.ShoppingListResult;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.recipe.MenuItem;
import com.example.ilinkbot.model.recipe.PlannedIngredient;
import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.example.ilinkbot.model.weekly.WeeklyWorkflowResult;
import com.example.ilinkbot.model.weather.WeatherRequest;
import com.example.ilinkbot.model.weather.WeatherResult;
import com.example.ilinkbot.model.exercise.ActivityEnergyResult;
import com.example.ilinkbot.model.exercise.EnergyOutResult;
import com.example.ilinkbot.model.exercise.WorkoutPlan;
import com.example.ilinkbot.model.exercise.WorkoutPlan.WorkoutItem;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import com.example.ilinkbot.model.date.DateResult;
import com.example.ilinkbot.router.FastTextRouteClassifier;
import com.example.ilinkbot.router.TextRouteResult;
import com.example.ilinkbot.service.date.DateService;
import com.example.ilinkbot.service.energy.HealthEnergyCalculator;
import com.example.ilinkbot.service.exercise.ActivityRecordService;
import com.example.ilinkbot.service.exercise.EnergyOutService;
import com.example.ilinkbot.service.exercise.ExerciseSummaryService;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.exercise.WorkoutPlanService;
import com.example.ilinkbot.service.grocery.GroceryService;
import com.example.ilinkbot.service.health.HealthSafetyService;
import com.example.ilinkbot.service.nutrition.NutritionService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.recipe.RecipeRequirementService;
import com.example.ilinkbot.service.recipe.RecipeService;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.example.ilinkbot.service.weekly.WeeklyHealthPublishingService;
import com.example.ilinkbot.service.weather.WeatherService;
import com.example.ilinkbot.skill.runtime.SkillExecutionService;
import com.example.ilinkbot.skill.runtime.SkillRegistry;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import com.example.ilinkbot.skill.runtime.audit.AuditRuntime;
import com.example.ilinkbot.skill.runtime.confirmation.ConfirmationRuntime;
import com.example.ilinkbot.skill.runtime.idempotency.IdempotencyRuntime;
import com.example.ilinkbot.skill.impl.BudgetValidator;
import com.example.ilinkbot.skill.impl.DinnerBudgetPlanningSkill;
import com.example.ilinkbot.skill.impl.HealthGoalPlanningSkill;
import com.example.ilinkbot.skill.impl.WeeklyPublishSkill;
import com.example.ilinkbot.skill.impl.WorkoutPlanningSkill;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import com.example.ilinkbot.skill.runtime.session.SkillSessionStore;
import com.example.ilinkbot.skill.runtime.session.SkillSessionStoreImpl;
import com.example.ilinkbot.db.repository.WorkoutPlanRepository;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillPipelineIntegrationTests {

    @TempDir
    Path tempDir;

    private final UserHealthProfileService profileService = mock(UserHealthProfileService.class);
    private final PantryService pantryService = mock(PantryService.class);
    private final RecipeService recipeService = mock(RecipeService.class);
    private final RecipeRequirementService requirementService = mock(RecipeRequirementService.class);
    private final NutritionService nutritionService = mock(NutritionService.class);
    private final GroceryService groceryService = mock(GroceryService.class);
    private final WorkoutPlanService workoutPlanService = mock(WorkoutPlanService.class);
    private final WorkoutPlanRepository workoutPlanRepository = mock(WorkoutPlanRepository.class);
    private final EnergyOutService energyOutService = mock(EnergyOutService.class);
    private final ActivityRecordService activityRecordService = mock(ActivityRecordService.class);
    private final ExerciseSummaryService exerciseSummaryService = mock(ExerciseSummaryService.class);
    private final HealthSafetyService safetyService = mock(HealthSafetyService.class);
    private final WeatherService weatherService = mock(WeatherService.class);
    private final DateService dateService = mock(DateService.class);
    private final WeeklyHealthPublishingService weeklyPublishingService = mock(WeeklyHealthPublishingService.class);
    private final IntentModelClient intentModelClient = mock(IntentModelClient.class);

    private ClockProvider clock;
    private SkillRuntimeProperties properties;
    private SkillMessagePipeline pipeline;
    private SkillSessionStore sessionStore;
    private ConversationRuntimeContextRepository runtimeRepository;
    private SkillConfirmationRepository confirmationRepository;
    private DataSource dataSource;
    private ConversationIdResolver conversationIdResolver;

    @BeforeEach
    void setUp() {
        dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "pipeline.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        clock = SkillRuntimeTestSupport.clock();
        properties = SkillRuntimeTestSupport.properties();
        when(profileService.findByUserId(1L)).thenReturn(Optional.of(profile()));
        when(profileService.getWeightKg(1L)).thenReturn(70.0);
        when(pantryService.listByDatabaseUserId(1L)).thenReturn(PantryResult.list(
                List.of(new PantryResult.PantryItem("鸡蛋", BigDecimal.ONE, "个"))));
        when(requirementService.parse(anyString())).thenReturn(new UserRecipeRequest());
        when(safetyService.shouldBlockWorkout(any())).thenReturn(false);
        when(energyOutService.calculate(any(), eq(30))).thenReturn(EnergyOutResult.success(300, 270, 330, "calc"));
        when(workoutPlanService.generate(any(WorkoutPlanRequest.class))).thenReturn(WorkoutPlan.success(
                null, 300, 280, List.of(new WorkoutItem("RUNNING", "慢跑", 30, "MEDIUM", null, null, 280.0))));

        SkillSessionRepository sessionRepository = new SkillSessionRepository(
                SkillRuntimeTestSupport.jdbc(dataSource), SkillRuntimeTestSupport.mapper());
        runtimeRepository = new ConversationRuntimeContextRepository(
                SkillRuntimeTestSupport.jdbc(dataSource), SkillRuntimeTestSupport.mapper());
        confirmationRepository = new SkillConfirmationRepository(SkillRuntimeTestSupport.jdbc(dataSource));
        SkillIdempotencyRepository idempotencyRepository = new SkillIdempotencyRepository(
                SkillRuntimeTestSupport.jdbc(dataSource));
        SkillExecutionAuditRepository auditRepository = new SkillExecutionAuditRepository(
                SkillRuntimeTestSupport.jdbc(dataSource));
        ConversationSummaryRepository summaryRepository = new ConversationSummaryRepository(
                SkillRuntimeTestSupport.jdbc(dataSource), SkillRuntimeTestSupport.mapper());

        sessionStore = new SkillSessionStoreImpl(sessionRepository, clock);
        RuntimeContextStore runtimeStore = new RuntimeContextStore(runtimeRepository, clock);
        ConfirmationRuntime confirmationRuntime = new ConfirmationRuntime(confirmationRepository, clock);
        IdempotencyRuntime idempotencyRuntime = new IdempotencyRuntime(idempotencyRepository, clock,
                SkillRuntimeTestSupport.mapper(), properties);
        AuditRuntime auditRuntime = new AuditRuntime(auditRepository);
        ConversationSummaryService summaryService = new ConversationSummaryService(summaryRepository, clock);

        HealthGoalPlanningSkill healthSkill = new HealthGoalPlanningSkill(profileService, new HealthEnergyCalculator());
        DinnerBudgetPlanningSkill dinnerSkill = new DinnerBudgetPlanningSkill(
                profileService, pantryService, recipeService, requirementService,
                nutritionService, groceryService, new BudgetValidator());
        WorkoutPlanningSkill workoutSkill = new WorkoutPlanningSkill(
                workoutPlanService, workoutPlanRepository, energyOutService, profileService,
                activityRecordService, exerciseSummaryService, safetyService, clock);
        WeeklyPublishSkill weeklySkill = new WeeklyPublishSkill(weeklyPublishingService);
        SkillRegistry registry = new SkillRegistry(List.of(healthSkill, dinnerSkill, workoutSkill, weeklySkill));
        SkillExecutionService execution = new SkillExecutionService(
                registry, sessionStore, confirmationRuntime, idempotencyRuntime, auditRuntime,
                clock, properties, SkillRuntimeTestSupport.mapper());

        BotUserResolver userResolver = mock(BotUserResolver.class);
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        conversationIdResolver = new ConversationIdResolver(properties);
        RequestContextFactory requestFactory = new RequestContextFactory(
                conversationIdResolver, userResolver, clock);
        ContextAssembler assembler = new ContextAssembler(runtimeStore, sessionStore, confirmationRuntime,
                properties);
        ControlCommandMatcher controlMatcher = new ControlCommandMatcher();
        ExpectedInputMatcher expectedMatcher = new ExpectedInputMatcher(clock);
        RuleBasedSkillRouter ruleRouter = new RuleBasedSkillRouter();
        IntentModelRouter intentRouter = new IntentModelRouter(registry, intentModelClient, properties);
        LegacyReadOnlyDelegate legacy = new LegacyReadOnlyDelegate(
                weatherService, dateService, pantryService, userResolver);
        pipeline = new SkillMessagePipeline(
                properties, requestFactory, assembler, runtimeStore, sessionStore, controlMatcher,
                expectedMatcher, ruleRouter, intentRouter, legacy, execution, summaryService, registry, clock,
                new FastTextRouteClassifier(), new RoutingMetricsRecorder(auditRuntime, clock));
    }

    @Test
    void fieldAnswerIsMatchedLocallyWithoutCallingIntentModel() {
        Optional<TextRouteResult> first = pipeline.route("u1", "帮我安排训练", null, null);
        assertThat(first).isPresent();
        assertThat(first.get().reply()).contains("多长时间");

        Optional<TextRouteResult> second = pipeline.route("u1", "30分钟", null, null);
        assertThat(second).isPresent();
        assertThat(second.get().reply()).contains("训练计划");
        verify(intentModelClient, never()).classify(anyString(), any());
    }

    @Test
    void weeklyFieldAnswerIsNotHijackedByDinnerRule() {
        when(weeklyPublishingService.prepare(anyString(), isNull(), any(BigDecimal.class), isNull(),
                isNull(), isNull(), eq(false), anyList()))
                .thenReturn(WeeklyWorkflowResult.failure("PREPARE", "MISSING_REQUIRED_FIELDS",
                        "缺少人数、预算或周一日期", List.of("peopleCount", "weekStart")));
        Optional<TextRouteResult> first = pipeline.route("u1",
                "下周要减脂，预算300，冰箱还有鸡胸肉，帮我排下周菜谱并按时发小红书", null, null);
        assertThat(first).isPresent();
        assertThat(first.get().reply()).contains("请补充人数、预算和周一日期");

        when(weeklyPublishingService.prepare(anyString(), eq(3), any(BigDecimal.class), isNull(),
                eq("2026-08-03"), isNull(), eq(false), eq(List.of("鸡胸肉"))))
                .thenReturn(new WeeklyWorkflowResult(true, "PREPARE", "AWAITING_CONFIRMATION",
                        11L, 22L, "2026-08-03", null,
                        BigDecimal.valueOf(700), BigDecimal.valueOf(700), true, 7,
                        List.of(new WeeklyWorkflowResult.WeeklyDaySummary(
                                "2026-08-03", List.of("鸡胸肉炒时蔬"), null)),
                        List.<Long>of(), List.<String>of(), null, null));

        Optional<TextRouteResult> second = pipeline.route("u1", "3个人，预算700，从2026-08-03开始", null, null);
        assertThat(second).isPresent();
        assertThat(second.get().reply()).contains("七天菜单").doesNotContain("今晚菜单");
        verify(weeklyPublishingService).prepare("u1", 3, new BigDecimal("700.0"), null,
                "2026-08-03", null, false, List.of("鸡胸肉"));
        verify(intentModelClient, never()).classify(anyString(), any());
    }

    @Test
    void whyNotUsedQuestionAdjustsPendingWeeklyPlan() {
        when(weeklyPublishingService.prepare(anyString(), eq(3), any(BigDecimal.class), isNull(),
                eq("2026-08-03"), isNull(), eq(false), anyList()))
                .thenReturn(new WeeklyWorkflowResult(true, "PREPARE", "AWAITING_CONFIRMATION",
                        31L, 42L, "2026-08-03", null,
                        BigDecimal.valueOf(700), BigDecimal.valueOf(700), true, 7,
                        List.of(new WeeklyWorkflowResult.WeeklyDaySummary(
                                "2026-08-03", List.of("红烧排骨"), null)),
                        List.<Long>of(), List.<String>of(), null, null));
        pipeline.route("u1", "帮我排一周菜单，3个人，预算700，从2026-08-03开始", null, null);

        when(weeklyPublishingService.adjust(eq("u1"), isNull(), eq("把鸡胸肉安排进菜单")))
                .thenReturn(new WeeklyWorkflowResult(true, "ADJUST", "AWAITING_CONFIRMATION",
                        32L, 42L, "2026-08-03", null,
                        BigDecimal.valueOf(700), BigDecimal.valueOf(700), true, 7,
                        List.of(new WeeklyWorkflowResult.WeeklyDaySummary(
                                "2026-08-03", List.of("香煎鸡胸肉"), null)),
                        List.<Long>of(), List.<String>of(), null, null));

        Optional<TextRouteResult> reply = pipeline.route("u1", "怎么还是没有用到鸡胸肉", null, null);
        assertThat(reply).isPresent();
        assertThat(reply.get().reply()).contains("香煎鸡胸肉");
        verify(weeklyPublishingService).adjust("u1", null, "把鸡胸肉安排进菜单");
        verify(intentModelClient, never()).classify(anyString(), any());
    }

    @Test
    void newWeeklyRequestDoesNotReuseConfirmedSessionParameters() {
        when(weeklyPublishingService.prepare(anyString(), eq(3), any(BigDecimal.class), isNull(),
                eq("2026-08-03"), isNull(), eq(false), anyList()))
                .thenReturn(new WeeklyWorkflowResult(true, "PREPARE", "AWAITING_CONFIRMATION",
                        21L, 32L, "2026-08-03", null,
                        BigDecimal.valueOf(700), BigDecimal.valueOf(700), true, 7,
                        List.of(new WeeklyWorkflowResult.WeeklyDaySummary(
                                "2026-08-03", List.of("番茄炒蛋"), null)),
                        List.<Long>of(), List.<String>of(), null, null));
        Optional<TextRouteResult> first = pipeline.route("u1",
                "帮我排一周菜单，3个人，预算700，从2026-08-03开始", null, null);
        assertThat(first).isPresent();
        assertThat(first.get().reply()).contains("七天菜单");

        when(weeklyPublishingService.prepare(anyString(), isNull(), any(BigDecimal.class), isNull(),
                isNull(), isNull(), eq(false), anyList()))
                .thenReturn(WeeklyWorkflowResult.failure("PREPARE", "MISSING_REQUIRED_FIELDS",
                        "请补充人数、预算和周一日期", List.of("peopleCount", "weekStart")));

        Optional<TextRouteResult> second = pipeline.route("u1",
                "下周要减脂，预算300，帮我重新排一周菜单", null, null);
        assertThat(second).isPresent();
        assertThat(second.get().reply()).contains("请补充人数、预算和周一日期")
                .doesNotContain("番茄炒蛋");
        String conversationId = conversationIdResolver.resolve("WECHAT", "u1");
        ConversationRuntimeContext runtime = runtimeRepository
                .findByConversationAndUser(conversationId, 1L).orElseThrow();
        assertThat(runtime.pausedSkillSessionIds()).hasSize(1);
        verify(intentModelClient, never()).classify(anyString(), any());
    }

    @Test
    void legacyReadOnlyInterruptPreservesActiveSession() {
        pipeline.route("u1", "帮我安排训练", null, null);
        when(weatherService.query(any(WeatherRequest.class))).thenReturn(
                WeatherResult.current("杭州", null, "2026-08-04", null, "小雨", "28", null, "80", null, null, "2"));

        Optional<TextRouteResult> interrupt = pipeline.route("u1", "杭州明天会下雨吗", null, null);
        assertThat(interrupt).isPresent();
        assertThat(interrupt.get().reply()).contains("还在进行");
        String conversationId = conversationIdResolver.resolve("WECHAT", "u1");
        assertThat(sessionStore.findActiveByConversation(conversationId, 1L))
                .isPresent()
                .get()
                .extracting(SkillSession::currentState)
                .isEqualTo(SkillSessionState.ACTIVE);
    }

    @Test
    void newTopicPausesPreviousSkillSession() {
        pipeline.route("u1", "帮我安排训练", null, null);
        when(recipeService.generate(any(UserRecipeRequest.class), any(), any()))
                .thenReturn(recipePlan("西红柿炒鸡蛋"));
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.success(
                BigDecimal.valueOf(600), BigDecimal.valueOf(30), BigDecimal.valueOf(20),
                BigDecimal.valueOf(60), BigDecimal.valueOf(5), 2, List.of()));
        when(groceryService.generateShoppingList(any(), any())).thenReturn(ShoppingListResult.success(
                List.of(ShoppingItem.unpriced("西红柿", BigDecimal.valueOf(2), "个")), List.of()));
        when(groceryService.estimateCost(any(), any())).thenReturn(GroceryCostResult.success(
                BigDecimal.valueOf(30), BigDecimal.valueOf(100),
                List.of(ShoppingItem.unpriced("西红柿", BigDecimal.valueOf(2), "个"))));

        pipeline.route("u1", "帮我按现有库存安排两人晚餐，预算100", null, null);
        String conversationId = conversationIdResolver.resolve("WECHAT", "u1");
        ConversationRuntimeContext runtime = runtimeRepository
                .findByConversationAndUser(conversationId, 1L).orElseThrow();
        assertThat(runtime.activeSkillSessionId()).isNotBlank();
        assertThat(runtime.pausedSkillSessionIds()).hasSize(1);
        SkillSession active = sessionStore.findById(runtime.activeSkillSessionId(), 1L).orElseThrow();
        assertThat(active.skillCode()).isEqualTo("DINNER_BUDGET_PLANNING");
        SkillSession paused = sessionStore.findById(runtime.pausedSkillSessionIds().get(0), 1L).orElseThrow();
        assertThat(paused.skillCode()).isEqualTo("WORKOUT_PLANNING");
        assertThat(paused.currentState()).isEqualTo(SkillSessionState.PAUSED);
    }

    @Test
    void vagueConfirmationDoesNotConfirmHighRiskAction() {
        Optional<TextRouteResult> record = pipeline.route("u1", "我刚跑完5公里", null, null);
        assertThat(record.get().reply()).contains("运动类型和时长");
        Optional<TextRouteResult> detail = pipeline.route("u1", "跑步30分钟", null, null);
        assertThat(detail.get().reply()).contains("确认记录运动");
        String conversationId = conversationIdResolver.resolve("WECHAT", "u1");
        ConversationRuntimeContext runtime = runtimeRepository
                .findByConversationAndUser(conversationId, 1L).orElseThrow();
        assertThat(runtime.pendingConfirmationId()).isNotBlank();

        Optional<TextRouteResult> vagueReply = pipeline.route("u1", "好", null, null);
        assertThat(vagueReply).isPresent();
        assertThat(vagueReply.get().reply()).contains("明确");
        assertThat(confirmationRepository.findById(runtime.pendingConfirmationId())
                .get().status().name()).isEqualTo("PENDING");
        verify(activityRecordService, never()).record(any(Long.class), any(), any(Double.class));
    }

    @Test
    void legacyToolDomainDoesNotReachIntentModel() {
        Optional<TextRouteResult> result = pipeline.route("u1", "查询我的小红书笔记数据", null, null);
        assertThat(result).isEmpty();
        verify(intentModelClient, never()).classify(anyString(), any());
    }

    @Test
    void currentTimeIsDelegatedAsReadOnlyInterrupt() {
        pipeline.route("u1", "帮我安排训练", null, null);
        when(dateService.resolve(anyString())).thenReturn(
                DateResult.success("现在几点", "2026-08-03", "09:30", "星期三", "Asia/Shanghai"));

        Optional<TextRouteResult> timeReply = pipeline.route("u1", "现在几点", null, null);
        assertThat(timeReply).isPresent();
        assertThat(timeReply.get().reply()).contains("09:30").contains("还在进行");
        verify(intentModelClient, never()).classify(anyString(), any());
    }

    @Test
    void resumeContinuesPausedSkillSession() {
        pipeline.route("u1", "帮我安排训练", null, null);
        pipeline.route("u1", "暂停", null, null);
        String conversationId = conversationIdResolver.resolve("WECHAT", "u1");
        ConversationRuntimeContext paused = runtimeRepository
                .findByConversationAndUser(conversationId, 1L).orElseThrow();
        assertThat(paused.pausedSkillSessionIds()).hasSize(1);

        Optional<TextRouteResult> resumed = pipeline.route("u1", "继续", null, null);
        assertThat(resumed).isPresent();
        assertThat(resumed.get().reply()).contains("已恢复");
        ConversationRuntimeContext after = runtimeRepository
                .findByConversationAndUser(conversationId, 1L).orElseThrow();
        assertThat(after.activeSkillSessionId()).isEqualTo(paused.pausedSkillSessionIds().get(0));
        assertThat(after.pausedSkillSessionIds()).isEmpty();
    }

    @Test
    void explicitConfirmationExecutesExactlyOnce() {
        pipeline.route("u1", "我刚跑完5公里", null, null);
        pipeline.route("u1", "跑步30分钟", null, null);
        when(activityRecordService.record(eq(1L), any(), eq(70.0)))
                .thenReturn(ActivityEnergyResult.success("RUNNING", "跑步", 30, 5.0, 280.0));

        Optional<TextRouteResult> confirmed = pipeline.route("u1", "确认记录运动", null, null);
        assertThat(confirmed).isPresent();
        assertThat(confirmed.get().reply()).contains("已记录");
        verify(activityRecordService, times(1)).record(eq(1L), any(), eq(70.0));

        pipeline.route("u1", "确认记录运动", null, null);
        verify(activityRecordService, times(1)).record(eq(1L), any(), eq(70.0));
    }

    @Test
    void generatedPlanCanBeSetAsDailyGoalAndConfirmationSavesOnce() {
        Optional<TextRouteResult> generated = pipeline.route("u1", "准备跑5公里，30分钟", null, null);
        assertThat(generated).isPresent();
        assertThat(generated.get().reply()).contains("已生成训练计划");

        Optional<TextRouteResult> accepted = pipeline.route("u1", "就用这个计划", null, null);
        assertThat(accepted).isPresent();
        assertThat(accepted.get().reply()).contains("确认设置目标");

        when(workoutPlanService.save(eq(1L), any(WorkoutPlan.class)))
                .thenReturn(WorkoutPlan.success(10L, 300, 280, List.of(
                        new WorkoutItem("RUNNING", "慢跑", 30, "MEDIUM", null, null, 280.0))));

        Optional<TextRouteResult> confirmed = pipeline.route("u1", "确认设置目标", null, null);
        assertThat(confirmed).isPresent();
        assertThat(confirmed.get().reply()).contains("已设置今日运动目标");
        verify(workoutPlanService, times(1)).save(eq(1L), any(WorkoutPlan.class));

        // 重复确认幂等：不重复保存计划目标。
        pipeline.route("u1", "确认设置目标", null, null);
        verify(workoutPlanService, times(1)).save(eq(1L), any(WorkoutPlan.class));
    }

    @Test
    void generatePlanAsksForActivityLevelAndAcceptsChineseAnswer() {
        when(profileService.findByUserId(1L)).thenReturn(Optional.of(
                new UserHealthProfileRecord(1L, 1L, 70.0, 175.0, 21, "MALE", null,
                        "FAT_LOSS", null, OffsetDateTime.now(), OffsetDateTime.now())));

        Optional<TextRouteResult> first = pipeline.route("u1", "准备跑5公里，30分钟", null, null);
        assertThat(first).isPresent();
        assertThat(first.get().reply()).contains("活动水平");

        Optional<TextRouteResult> answered = pipeline.route("u1", "中度活动", null, null);
        assertThat(answered).isPresent();
        assertThat(answered.get().reply()).contains("已生成训练计划");
        verify(workoutPlanService, times(1)).generate(any(WorkoutPlanRequest.class));
    }

    @Test
    void healthProfileStatementRoutesByRuleAndConfirmationSurvivesPreviewKeyReorder() {
        when(profileService.saveOrUpdate(eq(1L), eq(70.0), eq(175.0), eq(21), eq("MALE"),
                eq("MODERATELY_ACTIVE"), eq("MAINTENANCE"), isNull()))
                .thenReturn(new UserHealthProfileRecord(1L, 1L, 70.0, 175.0, 21, "MALE",
                        "MODERATELY_ACTIVE", "MAINTENANCE", null,
                        OffsetDateTime.now(), OffsetDateTime.now()));

        Optional<TextRouteResult> preview = pipeline.route("u1", "我身高175，体重70kg，男，21岁", null, null);
        assertThat(preview).isPresent();
        assertThat(preview.get().reply()).contains("确认更新档案");

        // 模拟旧版存库把 preview_data 键序重排为字母序：确认哈希必须与键序无关。
        String conversationId = conversationIdResolver.resolve("WECHAT", "u1");
        ConversationRuntimeContext runtime = runtimeRepository
                .findByConversationAndUser(conversationId, 1L).orElseThrow();
        // 模拟旧版存库把 preview_data 键序重排：解析后按 TreeMap 写回。
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(dataSource);
        String previewJson = jdbc.queryForObject(
                "SELECT preview_data FROM skill_session WHERE session_id=?",
                String.class, runtime.activeSkillSessionId());
        ObjectMapper reorderMapper = new ObjectMapper();
        try {
            java.util.Map<String, Object> parsed = reorderMapper.readValue(previewJson,
                    new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, Object>>() { });
            jdbc.update("UPDATE skill_session SET preview_data=? WHERE session_id=?",
                    reorderMapper.writeValueAsString(new java.util.TreeMap<>(parsed)),
                    runtime.activeSkillSessionId());
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IllegalStateException("重排 preview_data 失败", exception);
        }

        Optional<TextRouteResult> confirmed = pipeline.route("u1", "确认更新档案", null, null);
        assertThat(confirmed).isPresent();
        assertThat(confirmed.get().reply()).contains("健康档案已更新");
        verify(profileService, times(1)).saveOrUpdate(eq(1L), eq(70.0), eq(175.0), eq(21), eq("MALE"),
                eq("MODERATELY_ACTIVE"), eq("MAINTENANCE"), isNull());
        // 建档陈述句必须由规则确定性路由，不依赖意图模型（避免模型歧义导致路由不稳定）。
        verify(intentModelClient, never()).classify(anyString(), anyList());
    }

    @Test
    void workoutConfirmWithoutHealthProfileReturnsClearFailure() {
        when(profileService.getWeightKg(1L)).thenThrow(new IllegalStateException("weight unavailable"));

        Optional<TextRouteResult> first = pipeline.route("u1", "我刚跑完5公里", null, null);
        assertThat(first).isPresent();
        Optional<TextRouteResult> detail = pipeline.route("u1", "跑步30分钟", null, null);
        assertThat(detail).isPresent();
        assertThat(detail.get().reply()).contains("确认记录运动");

        Optional<TextRouteResult> confirmed = pipeline.route("u1", "确认记录运动", null, null);
        assertThat(confirmed).isPresent();
        assertThat(confirmed.get().reply()).contains("体重");
        verify(activityRecordService, never()).record(any(Long.class), any(), any(Double.class));
    }

    @Test
    void disabledSkillRuntimeFallsBackCompletely() {
        properties.setEnabled(false);
        assertThat(pipeline.route("u1", "帮我安排训练", null, null)).isEmpty();
        assertThat(pipeline.route("u1", "我刚跑完5公里", null, null)).isEmpty();
        verify(intentModelClient, never()).classify(anyString(), any());
    }

    @Test
    void confirmWithoutActiveSkillSessionFallsThroughForOtherFlows() {
        properties.setIntentModelEnabled(false);
        // 无技能会话时，"确认立即发布"不能被技能管线吞掉（会挡住单篇/周计划发布确认）
        assertThat(pipeline.route("u1", "确认立即发布", null, null)).isEmpty();
        verify(intentModelClient, never()).classify(anyString(), any());
    }

    @Test
    void mixedDinnerAndWeatherSavesParamsThenExecutesReadOnly() {
        when(weatherService.query(any(WeatherRequest.class))).thenReturn(
                WeatherResult.current("杭州", null, "2026-08-04", null, "小雨", "28", null, "80", null, null, "2"));
        Optional<TextRouteResult> mixed = pipeline.route("u1", "两个人，预算100，顺便看看明天下雨吗", null, null);
        assertThat(mixed).isPresent();
        assertThat(mixed.get().reply()).contains("杭州");

        String conversationId = conversationIdResolver.resolve("WECHAT", "u1");
        ConversationRuntimeContext runtime = runtimeRepository
                .findByConversationAndUser(conversationId, 1L).orElseThrow();
        SkillSession dinner = sessionStore.findById(runtime.activeSkillSessionId(), 1L).orElseThrow();
        assertThat(dinner.skillCode()).isEqualTo("DINNER_BUDGET_PLANNING");
        assertThat(dinner.collectedParameters().get("peopleCount")).isEqualTo(2);
        assertThat(dinner.collectedParameters().get("budget")).isEqualTo(100.0);
        assertThat(runtime.lastReadOnlyIntent()).isEqualTo("WEATHER_QUERY");
    }

    private RecipePlanResult recipePlan(String name) {
        MenuItem item = new MenuItem();
        item.setName(name);
        item.setType("荤菜");
        item.setIngredients(List.of(new PlannedIngredient("鸡肉", BigDecimal.valueOf(200), "克")));
        return RecipePlanResult.success(List.of(item), List.of());
    }

    private UserHealthProfileRecord profile() {
        return new UserHealthProfileRecord(1L, 1L, 70.0, 175.0, 30, "MALE", "MODERATELY_ACTIVE",
                "MAINTENANCE", null, OffsetDateTime.now(), OffsetDateTime.now());
    }
}
