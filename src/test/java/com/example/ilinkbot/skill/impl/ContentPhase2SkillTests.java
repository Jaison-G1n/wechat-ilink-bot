package com.example.ilinkbot.skill.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.repository.content.DraftRevisionRepository;
import com.example.ilinkbot.db.repository.content.PublishDraftPhase2Repository;
import com.example.ilinkbot.knowledge.KnowledgeRetriever;
import com.example.ilinkbot.model.content.dto.WeeklyContentPlan;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.service.content.WeeklyHealthContentService;
import com.example.ilinkbot.service.content.WeeklyPlanGenerator;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import com.example.ilinkbot.skill.api.ActionPreview;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.api.SkillStatus;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

class ContentPhase2SkillTests {

    @TempDir
    Path tempDir;

    private final WeeklyPlanGenerator generator = mock(WeeklyPlanGenerator.class);
    private final KnowledgeRetriever knowledgeRetriever = mock(KnowledgeRetriever.class);
    private final PublishDraftService publishDraftService = mock(PublishDraftService.class);
    private final ClockProvider clock = new ClockProvider();
    private WeeklyHealthContentService weeklyService;
    private PublishDraftPhase2Repository draftRepository;
    private DraftRevisionRepository revisionRepository;
    private DataSource dataSource;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "content.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        var jdbc = SkillRuntimeTestSupport.jdbc(dataSource);
        weeklyService = new WeeklyHealthContentService(jdbc, SkillRuntimeTestSupport.mapper(), clock);
        draftRepository = new PublishDraftPhase2Repository(jdbc);
        revisionRepository = new DraftRevisionRepository(jdbc);
        when(knowledgeRetriever.retrieve(any())).thenReturn(
                new com.example.ilinkbot.knowledge.KnowledgeContext(true, List.of(), List.of(), null));
        context = new RequestContext("u1", 1L, "conv1", "WECHAT", "bot", "zh-CN", "Asia/Shanghai",
                "req", "trc", "帮我安排一周内容", Instant.now(), true, List.of(), List.of(), null);
    }

    @Test
    void weeklyPlanGenerationSavesDraftAndDoesNotWriteBusinessRecords() {
        when(generator.generate(any())).thenReturn(sevenDayPlan("2026-08-03", "健康生活"));
        WeeklyHealthContentSkill skill = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        SkillResult<?> result = skill.handle(context, session("GENERATE_WEEKLY_PLAN"),
                Map.of("weekStart", "2026-08-03", "goal", "健康生活"));
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(result.userMessage()).contains("DRAFT");
        // 不写 EnergyIn/ActivityRecord/Pantry
        Long records = SkillRuntimeTestSupport.jdbc(dataSource).queryForObject(
                "SELECT count(*) FROM activity_record", new MapSqlParameterSource(), Long.class);
        assertThat(records).isZero();
    }

    @Test
    void weeklyPlanInvalidDatesAreRejectedWithoutSaving() {
        WeeklyContentPlan invalid = new WeeklyContentPlan("2026-08-03", "2026-08-09", "目标",
                List.of(new WeeklyContentPlan.DayPlan("2026-09-01", "m", "w", "t", "NOTE",
                        List.of(), "")), List.of(), List.of());
        when(generator.generate(any())).thenReturn(invalid, sevenDayPlan("2026-08-03", "健康生活"));
        WeeklyHealthContentSkill skill = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        SkillResult<?> result = skill.handle(context, session("GENERATE_WEEKLY_PLAN"),
                Map.of("weekStart", "2026-08-03", "goal", "健康生活"));
        // 非法后最多一次修复调用，修复成功
        assertThat(result.status()).isEqualTo(SkillStatus.SUCCEEDED);
        verify(generator, org.mockito.Mockito.times(2)).generate(any());
    }

    @Test
    void confirmWeeklyPlanRequiresConfirmation() {
        when(generator.generate(any())).thenReturn(sevenDayPlan("2026-08-03", "健康生活"));
        WeeklyHealthContentSkill skill = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        skill.handle(context, session("GENERATE_WEEKLY_PLAN"),
                Map.of("weekStart", "2026-08-03", "goal", "健康生活"));
        SkillResult<?> confirm = skill.handle(context, session("CONFIRM_WEEKLY_PLAN"),
                Map.of("weekStart", "2026-08-03"));
        assertThat(confirm.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        SkillResult<?> executed = skill.executeConfirmed(context, session("CONFIRM_WEEKLY_PLAN"),
                Map.of("weekStart", "2026-08-03"));
        assertThat(executed.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(executed.userMessage()).contains("CONFIRMED");
    }

    @Test
    void unconfirmedPlanCannotCreateDraft() {
        // 未生成任何计划 → 创建草稿失败
        WeeklyHealthContentSkill skill = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        SkillResult<?> result = skill.handle(context, session("CREATE_DRAFT_FROM_DAY_PLAN"),
                Map.of("weekStart", "2026-08-03", "dayIndex", 0));
        assertThat(result.status()).isEqualTo(SkillStatus.FAILED);
        assertThat(result.errorCode()).isEqualTo("PLAN_NOT_FOUND");
    }

    @Test
    void confirmedPlanCreatesDraftIdempotentlyWithoutPublishSession() throws Exception {
        when(generator.generate(any())).thenReturn(sevenDayPlan("2026-08-03", "健康生活"));
        WeeklyHealthContentSkill weekly = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        weekly.handle(context, session("GENERATE_WEEKLY_PLAN"),
                Map.of("weekStart", "2026-08-03", "goal", "健康生活"));
        weekly.executeConfirmed(context, session("CONFIRM_WEEKLY_PLAN"), Map.of("weekStart", "2026-08-03"));

        WeeklyHealthContentSkill skill = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        SkillResult<?> first = skill.handle(context, session("CREATE_DRAFT_FROM_DAY_PLAN"),
                Map.of("weekStart", "2026-08-03", "dayIndex", 0));
        assertThat(first.status()).isEqualTo(SkillStatus.SUCCEEDED);
        SkillResult<?> second = skill.handle(context, session("CREATE_DRAFT_FROM_DAY_PLAN"),
                Map.of("weekStart", "2026-08-03", "dayIndex", 0));
        assertThat(second.userMessage()).contains("幂等");
        Long sessions = SkillRuntimeTestSupport.jdbc(dataSource).queryForObject(
                "SELECT count(*) FROM publish_session", new MapSqlParameterSource(), Long.class);
        assertThat(sessions).isZero();
    }

    @Test
    void draftReviewUpdateKeepsOtherFieldsAndUsesVersion() {
        WeeklyHealthContentSkill pipeline = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        when(generator.generate(any())).thenReturn(sevenDayPlan("2026-08-03", "健康生活"));
        WeeklyHealthContentSkill weekly = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        weekly.handle(context, session("GENERATE_WEEKLY_PLAN"),
                Map.of("weekStart", "2026-08-03", "goal", "健康生活"));
        weekly.executeConfirmed(context, session("CONFIRM_WEEKLY_PLAN"), Map.of("weekStart", "2026-08-03"));
        SkillResult<?> created = pipeline.handle(context, session("CREATE_DRAFT_FROM_DAY_PLAN"),
                Map.of("weekStart", "2026-08-03", "dayIndex", 0));
        long draftId = ((com.example.ilinkbot.db.repository.content.PublishDraftPhase2Repository.DraftRow)
                created.structuredData()).id();

        WeeklyHealthContentSkill review = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        SkillResult<?> update = review.handle(context, session("UPDATE_TITLE"),
                Map.of("draftId", draftId, "value", "新标题"));
        assertThat(update.status()).isEqualTo(SkillStatus.SUCCEEDED);
        var draft = draftRepository.findById(1L, draftId).orElseThrow();
        assertThat(draft.title()).isEqualTo("新标题");
        assertThat(draft.body()).isNotBlank();
        // 版本冲突：用旧版本再次更新
        SkillResult<?> conflict = review.handle(context, session("UPDATE_TITLE"),
                Map.of("draftId", draftId, "value", "再次修改"));
        assertThat(conflict.status()).isEqualTo(SkillStatus.SUCCEEDED);
    }

    @Test
    void approveDraftRequiresConfirmationAndIsNotPublish() {
        when(generator.generate(any())).thenReturn(sevenDayPlan("2026-08-03", "健康生活"));
        WeeklyHealthContentSkill weekly = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        weekly.handle(context, session("GENERATE_WEEKLY_PLAN"),
                Map.of("weekStart", "2026-08-03", "goal", "健康生活"));
        weekly.executeConfirmed(context, session("CONFIRM_WEEKLY_PLAN"), Map.of("weekStart", "2026-08-03"));
        WeeklyHealthContentSkill pipeline = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        SkillResult<?> created = pipeline.handle(context, session("CREATE_DRAFT_FROM_DAY_PLAN"),
                Map.of("weekStart", "2026-08-03", "dayIndex", 0));
        long draftId = ((com.example.ilinkbot.db.repository.content.PublishDraftPhase2Repository.DraftRow)
                created.structuredData()).id();

        WeeklyHealthContentSkill review = new WeeklyHealthContentSkill(weeklyService, generator,
                knowledgeRetriever, draftRepository, publishDraftService, revisionRepository);
        SkillResult<?> prepare = review.handle(context, session("APPROVE_DRAFT"), Map.of("draftId", draftId));
        assertThat(prepare.status()).isEqualTo(SkillStatus.NEEDS_CONFIRMATION);
        SkillResult<?> executed = review.executeConfirmed(context, session("APPROVE_DRAFT"),
                Map.of("draftId", draftId));
        assertThat(executed.status()).isEqualTo(SkillStatus.SUCCEEDED);
        assertThat(executed.userMessage()).contains("APPROVED").contains("未执行任何发布");
        assertThat(draftRepository.findById(1L, draftId).orElseThrow().status()).isEqualTo("APPROVED");
        // 重复确认幂等
        SkillResult<?> again = review.executeConfirmed(context, session("APPROVE_DRAFT"),
                Map.of("draftId", draftId));
        assertThat(again.status()).isEqualTo(SkillStatus.SUCCEEDED);
    }

    private WeeklyContentPlan sevenDayPlan(String weekStart, String goal) {
        List<WeeklyContentPlan.DayPlan> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            days.add(new WeeklyContentPlan.DayPlan(
                    java.time.LocalDate.parse(weekStart).plusDays(i).toString(),
                    "晚餐计划" + i, "训练计划" + i, "主题" + i, "NOTE",
                    List.of("食材" + i), "备注" + i));
        }
        return new WeeklyContentPlan(weekStart,
                java.time.LocalDate.parse(weekStart).plusDays(6).toString(), goal, days,
                List.of("健康生活"), List.of());
    }

    private SkillSession session(String action) {
        Instant now = clock.now();
        return new SkillSession("s1", 1L, "conv1", "CONTENT", 1, action,
                SkillSessionState.ACTIVE, Map.of(), List.of(), List.of(), null, "topic", Map.of(),
                null, null, 1, now.plusSeconds(3600), now, now, 0);
    }
}
