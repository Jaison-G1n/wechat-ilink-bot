package com.example.ilinkbot.service.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.db.repository.content.PublishDraftRepository;
import com.example.ilinkbot.db.repository.content.WeeklyPlanRepository;
import com.example.ilinkbot.exception.ContentException;
import com.example.ilinkbot.model.content.dto.DailyContentResult;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.GenerateContentRequest;
import com.example.ilinkbot.model.content.enums.ContentCategory;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.example.ilinkbot.service.content.ContentGenerationService;
import com.example.ilinkbot.service.content.ContentGenerationService.GenerationResult;
import com.example.ilinkbot.service.content.ContentGenerationService.AiParsedContent;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DailyContentServiceTests {

    private final BotUserResolver userResolver = mock();
    private final WeeklyPlanRepository weeklyPlanRepository = mock();
    private final DailyContentPlanRepository dailyContentPlanRepository = mock();
    private final PublishDraftRepository publishDraftRepository = mock();
    private final ContentGenerationService contentGenerationService = mock();
    private DailyContentService service;

    private final OffsetDateTime now = OffsetDateTime.now();
    private final WeeklyPlanRecord weeklyPlan = new WeeklyPlanRecord(1L, 1L, "2026-07-27",
            "{\"meal\":\"test\"}", "{\"workout\":\"test\"}", "[\"周一·饮食\"]",
            "[]", "{}", null, "weekly_key", now, now, now);

    private final AiParsedContent fullAiContent = new AiParsedContent(
            "今日减脂餐分享", "今天做了低卡减脂餐，超级好吃！",
            List.of("减脂", "健康饮食", "健身餐"), "减脂餐来了",
            List.of("A healthy meal plate", "Cooking process", "Final dish"),
            List.of(new ContentGenerationService.IngredientItem("鸡胸肉", BigDecimal.valueOf(200), "g")),
            List.of("步骤1", "步骤2"), "营养概要", "训练内容",
            "视频脚本", "大家好，今天分享一道减脂餐",
            List.of("分镜1", "分镜2"), "12:00", "", List.of());

    @BeforeEach
    void setUp() {
        service = new DailyContentService(userResolver, weeklyPlanRepository,
                dailyContentPlanRepository, publishDraftRepository, contentGenerationService);
    }

    @Test
    void rejectsMissingFields() {
        assertThat(service.generateDailyContent(null).success()).isFalse();
        assertThat(service.generateDailyContent(new GenerateContentRequest("u1", 1L, null, null, "key")).success()).isFalse();
        assertThat(service.generateDailyContent(new GenerateContentRequest("u1", 1L, "2026-07-27", null, null)).success()).isFalse();
        assertThat(service.generateDailyContent(new GenerateContentRequest(null, 1L, "2026-07-27", null, "key")).success()).isFalse();
    }

    @Test
    void returnsExistingOnIdempotentCallWithUserBoundary() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var existing = new DailyContentPlanRecord(42L, 1L, "2026-07-27",
                "标题", "正文", "[\"标签\"]", "封面", "[]", "[]", "[]", "{}",
                "", "", "", "[]", "", null, "daily_key", "GENERATED", now, now, now, "[]");
        when(dailyContentPlanRepository.findByUniqueKeyAndUserId(1L, "daily_key", 1L))
                .thenReturn(Optional.of(existing));

        DailyContentResult result = service.generateDailyContent(
                new GenerateContentRequest("u1", 1L, "2026-07-27", ContentCategory.DIARY, "daily_key"));
        assertThat(result.success()).isTrue();
        assertThat(result.planId()).isEqualTo(42L);
        verify(dailyContentPlanRepository, never()).insert(anyLong(), anyString(), anyString());
    }

    @Test
    void throwsWhenWeeklyPlanNotFound() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(weeklyPlanRepository.findByIdAndUserId(999L, 1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.generateDailyContent(
                new GenerateContentRequest("u1", 999L, "2026-07-27", ContentCategory.DIARY, "new_key")))
                .isInstanceOf(ContentException.class)
                .hasMessageContaining("weekly plan not found or access denied");
    }

    @Test
    void generatesContentSuccessfully() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(weeklyPlanRepository.findByIdAndUserId(1L, 1L)).thenReturn(Optional.of(weeklyPlan));
        var inserted = new DailyContentPlanRecord(42L, 1L, "2026-07-27",
                "", "", "[]", "", "[]", "[]", "[]", "{}",
                "", "", "", "[]", "", null, "new_key", "DRAFT", now, now, now, "[]");
        when(dailyContentPlanRepository.insert(1L, "2026-07-27", "new_key")).thenReturn(inserted);

        GenerationResult genResult = new GenerationResult(fullAiContent, "[{\"name\":\"鸡胸肉\",\"quantity\":200,\"unit\":\"g\"}]",
                "{\"calories\":500}", true, List.of());
        when(contentGenerationService.generateFullContent(any(), any(), anyString(), anyString()))
                .thenReturn(genResult);

        var updated = new DailyContentPlanRecord(42L, 1L, "2026-07-27",
                "今日减脂餐分享", "今天做了低卡减脂餐，超级好吃！",
                "[\"减脂\",\"健康饮食\",\"健身餐\"]", "减脂餐来了",
                "[\"A healthy meal plate\",\"Cooking process\",\"Final dish\"]",
                "[]", "[\"步骤1\",\"步骤2\"]", "{\"calories\":500}", "训练内容",
                "视频脚本", "大家好，今天分享一道减脂餐",
                "[\"分镜1\",\"分镜2\"]", "", "12:00", "new_key", "GENERATED", now, now, now,
                "[{\"name\":\"鸡胸肉\",\"quantity\":200,\"unit\":\"g\"}]");
        when(dailyContentPlanRepository.findById(42L)).thenReturn(Optional.of(updated));

        DailyContentResult result = service.generateDailyContent(
                new GenerateContentRequest("u1", 1L, "2026-07-27", ContentCategory.DIARY, "new_key"));
        assertThat(result.success()).isTrue();
        assertThat(result.contentTitle()).isEqualTo("今日减脂餐分享");
        assertThat(result.topicTags()).contains("减脂", "健康饮食", "健身餐");
        assertThat(result.imagePrompts()).hasSize(3);
        assertThat(result.ingredientsJson()).contains("鸡胸肉");
    }

    @Test
    void setsDraftStatusWhenNutritionIncomplete() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(weeklyPlanRepository.findByIdAndUserId(1L, 1L)).thenReturn(Optional.of(weeklyPlan));
        var inserted = new DailyContentPlanRecord(42L, 1L, "2026-07-27",
                "", "", "[]", "", "[]", "[]", "[]", "{}",
                "", "", "", "[]", "", null, "new_key", "DRAFT", now, now, now, "[]");
        when(dailyContentPlanRepository.insert(1L, "2026-07-27", "new_key")).thenReturn(inserted);

        GenerationResult genResult = new GenerationResult(fullAiContent, "[]",
                "{}", true, List.of());
        when(contentGenerationService.generateFullContent(any(), any(), anyString(), anyString()))
                .thenReturn(genResult);

        var updated = new DailyContentPlanRecord(42L, 1L, "2026-07-27",
                "今日减脂餐分享", "今天做了低卡减脂餐，超级好吃！",
                "[\"减脂\"]", "减脂餐来了", "[\"p1\"]", "[]", "[\"步骤1\"]", "{}",
                "训练", "脚本", "配音", "[]", "", "12:00", "new_key", "DRAFT", now, now, now, "[]");
        when(dailyContentPlanRepository.findById(42L)).thenReturn(Optional.of(updated));

        DailyContentResult result = service.generateDailyContent(
                new GenerateContentRequest("u1", 1L, "2026-07-27", ContentCategory.DIARY, "new_key"));
        assertThat(result.success()).isTrue();
        assertThat(result.status()).isEqualTo("DRAFT");
    }

    @Test
    void createDraftFromDailyContentRejectsNonGeneratedStatus() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var draftPlan = new DailyContentPlanRecord(42L, 1L, "2026-07-27",
                "标题", "正文", "[\"标签\"]", "封面", "[]", "[]", "[]", "{}",
                "", "", "", "[]", "", null, "key", "DRAFT", now, now, now, "[]");
        when(dailyContentPlanRepository.findByIdAndUserId(42L, 1L)).thenReturn(Optional.of(draftPlan));

        DraftResult result = service.createDraftFromDailyContent("u1", 42L);
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("INVALID_STATUS");
    }

    @Test
    void createDraftFromDailyContentAcceptsGeneratedStatus() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var generatedPlan = new DailyContentPlanRecord(42L, 1L, "2026-07-27",
                "标题", "正文", "[\"标签\"]", "封面", "[]", "[]", "[]", "{}",
                "", "", "", "[]", "", null, "key", "GENERATED", now, now, now, "[]");
        when(dailyContentPlanRepository.findByIdAndUserId(42L, 1L)).thenReturn(Optional.of(generatedPlan));
        when(publishDraftRepository.findByUniqueKey(1L, "draft_from_daily_42_1")).thenReturn(Optional.empty());
        var draft = new com.example.ilinkbot.db.model.content.PublishDraftRecord(100L, 1L, 42L,
                "标题", "正文", "[\"标签\"]", "封面", "GENERATING", "XIAOHONGSHU",
                "draft_from_daily_42_1", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.insert(1L, 42L, "标题", "正文", "[\"标签\"]", "封面",
                "draft_from_daily_42_1")).thenReturn(draft);

        DraftResult result = service.createDraftFromDailyContent("u1", 42L);
        assertThat(result.success()).isTrue();
        assertThat(result.draftId()).isEqualTo(100L);
    }

    @Test
    void respectsUserBoundaryForOtherUsersData() {
        when(userResolver.requireDatabaseUserId("u2")).thenReturn(2L);
        when(dailyContentPlanRepository.findByIdAndUserId(42L, 2L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createDraftFromDailyContent("u2", 42L))
                .isInstanceOf(ContentException.class)
                .hasMessageContaining("not found or access denied");
    }
}
