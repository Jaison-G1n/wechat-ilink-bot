package com.example.ilinkbot.service.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.PublishDraftRecord;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.db.repository.content.PublishDraftRepository;
import com.example.ilinkbot.model.content.enums.DraftStatus;
import com.example.ilinkbot.model.nutrition.NutritionIngredient;
import com.example.ilinkbot.model.nutrition.NutritionRequest;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.model.nutrition.IngredientNutrition;
import com.example.ilinkbot.service.content.ContentValidationService.ValidationItem;
import com.example.ilinkbot.service.content.ContentValidationService.ValidationResult;
import com.example.ilinkbot.service.nutrition.NutritionService;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ContentValidationServiceTests {

    private final DailyContentPlanRepository dailyContentPlanRepository = mock();
    private final PublishDraftRepository publishDraftRepository = mock();
    private final NutritionService nutritionService = mock();
    private final ContentValidationService service = new ContentValidationService(
            dailyContentPlanRepository, publishDraftRepository, nutritionService);

    @Test
    void returnsPlanNotFound() {
        when(dailyContentPlanRepository.findById(999L)).thenReturn(Optional.empty());
        List<ValidationItem> result = service.validateDailyContent(999L);
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().code()).isEqualTo("PLAN_NOT_FOUND");
    }

    @Test
    void validatesEmptyContent() {
        OffsetDateTime now = OffsetDateTime.now();
        DailyContentPlanRecord plan = new DailyContentPlanRecord(1L, 1L, "2026-07-27",
                "", "", "[]", "", "[]", "[]", "[]", "{}", "", "", "", "[]", "", null,
                "daily_1_2026-07-27", "GENERATED", now, now, now,
                "[]");
        when(dailyContentPlanRepository.findById(1L)).thenReturn(Optional.of(plan));
        List<ValidationItem> result = service.validateDailyContent(1L);
        assertThat(result.stream().filter(v -> !v.warning())).isNotEmpty();
        assertThat(result.stream().anyMatch(v -> v.code().equals("COVER_COPY_EMPTY"))).isTrue();
        assertThat(result.stream().anyMatch(v -> v.code().equals("IMAGE_PROMPTS_EMPTY"))).isTrue();
        assertThat(result.stream().anyMatch(v -> v.code().equals("INGREDIENTS_MISSING"))).isTrue();
        assertThat(result.stream().anyMatch(v -> v.code().equals("DISH_STEPS_MISSING"))).isTrue();
    }

    @Test
    void validatesCompleteContent() {
        OffsetDateTime now = OffsetDateTime.now();
        DailyContentPlanRecord plan = new DailyContentPlanRecord(1L, 1L, "2026-07-27",
                "今日减脂餐", "详细正文内容", "[\"减脂\",\"健身餐\"]", "封面文案",
                "[\"prompt1\"]", "[]", "[\"步骤1\",\"步骤2\"]", "{\"calories\":500}", "训练内容",
                "视频脚本", "配音稿", "[\"分镜1\"]", "", "12:00", "daily_1_2026-07-27", "GENERATED",
                now, now, now, "[{\"name\":\"鸡胸肉\",\"quantity\":200,\"unit\":\"g\"}]");
        when(dailyContentPlanRepository.findById(1L)).thenReturn(Optional.of(plan));
        List<ValidationItem> result = service.validateDailyContent(1L);
        assertThat(result.stream().anyMatch(v -> !v.warning())).isFalse();
    }

    @Test
    void detectsMissingCoverCopy() {
        OffsetDateTime now = OffsetDateTime.now();
        DailyContentPlanRecord plan = new DailyContentPlanRecord(1L, 1L, "2026-07-27",
                "标题", "正文", "[\"标签\"]", "", "[\"p1\"]", "[]", "[\"步骤1\"]",
                "{\"calories\":500}", "训练", "脚本", "配音", "[\"分镜\"]", "", "12:00",
                "key", "GENERATED", now, now, now,
                "[{\"name\":\"鸡胸肉\",\"quantity\":200,\"unit\":\"g\"}]");
        when(dailyContentPlanRepository.findById(1L)).thenReturn(Optional.of(plan));
        List<ValidationItem> result = service.validateDailyContent(1L);
        assertThat(result.stream().anyMatch(v -> v.code().equals("COVER_COPY_EMPTY"))).isTrue();
    }

    @Test
    void detectsEmptyImagePrompts() {
        OffsetDateTime now = OffsetDateTime.now();
        DailyContentPlanRecord plan = new DailyContentPlanRecord(1L, 1L, "2026-07-27",
                "标题", "正文", "[\"标签\"]", "封面", "[]", "[]", "[\"步骤1\"]",
                "{\"calories\":500}", "训练", "脚本", "配音", "[\"分镜\"]", "", "12:00",
                "key", "GENERATED", now, now, now,
                "[{\"name\":\"鸡胸肉\",\"quantity\":200,\"unit\":\"g\"}]");
        when(dailyContentPlanRepository.findById(1L)).thenReturn(Optional.of(plan));
        List<ValidationItem> result = service.validateDailyContent(1L);
        assertThat(result.stream().anyMatch(v -> v.code().equals("IMAGE_PROMPTS_EMPTY"))).isTrue();
    }

    @Test
    void detectsEmptyVideoScript() {
        OffsetDateTime now = OffsetDateTime.now();
        DailyContentPlanRecord plan = new DailyContentPlanRecord(1L, 1L, "2026-07-27",
                "标题", "正文", "[\"标签\"]", "封面", "[\"p1\"]", "[]", "[\"步骤1\"]",
                "{\"calories\":500}", "训练", "", "配音", "[\"分镜\"]", "", "12:00",
                "key", "GENERATED", now, now, now,
                "[{\"name\":\"鸡胸肉\",\"quantity\":200,\"unit\":\"g\"}]");
        when(dailyContentPlanRepository.findById(1L)).thenReturn(Optional.of(plan));
        List<ValidationItem> result = service.validateDailyContent(1L);
        assertThat(result.stream().anyMatch(v -> v.code().equals("VIDEO_SCRIPT_MISSING"))).isTrue();
    }

    @Test
    void detectsEmptyStoryboard() {
        OffsetDateTime now = OffsetDateTime.now();
        DailyContentPlanRecord plan = new DailyContentPlanRecord(1L, 1L, "2026-07-27",
                "标题", "正文", "[\"标签\"]", "封面", "[\"p1\"]", "[]", "[\"步骤1\"]",
                "{\"calories\":500}", "训练", "脚本", "配音", "[]", "", "12:00",
                "key", "GENERATED", now, now, now,
                "[{\"name\":\"鸡胸肉\",\"quantity\":200,\"unit\":\"g\"}]");
        when(dailyContentPlanRepository.findById(1L)).thenReturn(Optional.of(plan));
        List<ValidationItem> result = service.validateDailyContent(1L);
        assertThat(result.stream().anyMatch(v -> v.code().equals("STORYBOARD_MISSING"))).isTrue();
    }

    @Test
    void draftValidatesSourceFields() {
        OffsetDateTime now = OffsetDateTime.now();
        PublishDraftRecord draft = new PublishDraftRecord(100L, 1L, 1L,
                "标题", "正文", "[\"标签\"]", "封面", "GENERATING", "XIAOHONGSHU",
                "key", "DAILY_CONTENT", "", null, null, null, now, now);
        DailyContentPlanRecord source = new DailyContentPlanRecord(1L, 1L, "2026-07-27",
                "标题", "正文", "[\"标签\"]", "封面", "[]", "[]", "[]", "{}",
                "", "", "", "[]", "", null, "key", "GENERATED", now, now, now, "[]");
        when(publishDraftRepository.findById(100L)).thenReturn(Optional.of(draft));
        when(dailyContentPlanRepository.findById(1L)).thenReturn(Optional.of(source));
        List<ValidationItem> result = service.validateDraft(100L);
        assertThat(result.stream().anyMatch(v -> v.code().equals("INGREDIENTS_MISSING"))).isTrue();
        assertThat(result.stream().anyMatch(v -> v.code().equals("DISH_STEPS_MISSING"))).isTrue();
    }

    @Test
    void detectsEmptyPublishTime() {
        OffsetDateTime now = OffsetDateTime.now();
        DailyContentPlanRecord plan = new DailyContentPlanRecord(1L, 1L, "2026-07-27",
                "标题", "正文", "[\"标签\"]", "封面", "[\"p1\"]", "[]", "[\"步骤1\"]",
                "{\"calories\":500}", "训练", "脚本", "配音", "[\"分镜\"]", "", "",
                "key", "GENERATED", now, now, now,
                "[{\"name\":\"鸡胸肉\",\"quantity\":200,\"unit\":\"g\"}]");
        when(dailyContentPlanRepository.findById(1L)).thenReturn(Optional.of(plan));
        List<ValidationItem> result = service.validateDailyContent(1L);
        assertThat(result.stream().anyMatch(v -> v.code().equals("PUBLISH_TIME_MISSING"))).isTrue();
    }

    @Test
    void draftNotFound() {
        when(publishDraftRepository.findById(999L)).thenReturn(Optional.empty());
        List<ValidationItem> result = service.validateDraft(999L);
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().code()).isEqualTo("DRAFT_NOT_FOUND");
    }

    @Test
    void nutritionValidationPasses() {
        List<IngredientNutrition> ingredients = List.of(
                new IngredientNutrition("chicken", "chicken", "MEAT", BigDecimal.valueOf(100),
                        BigDecimal.valueOf(600), BigDecimal.valueOf(30), BigDecimal.valueOf(20),
                        BigDecimal.valueOf(60), BigDecimal.valueOf(10)));
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.success(BigDecimal.valueOf(600),
                BigDecimal.valueOf(30), BigDecimal.valueOf(20), BigDecimal.valueOf(60), BigDecimal.valueOf(10),
                1, ingredients));
        NutritionRequest request = new NutritionRequest(List.of(
                new NutritionIngredient("chicken", BigDecimal.valueOf(100), "g")), 1);
        ValidationResult result = service.validateNutrition(request);
        assertThat(result.success()).isTrue();
    }

    @Test
    void nutritionValidationFailsWhenCaloriesTooHigh() {
        List<IngredientNutrition> ingredients = List.of(
                new IngredientNutrition("pizza", "pizza", "MEAL", BigDecimal.valueOf(300),
                        BigDecimal.valueOf(1500), BigDecimal.valueOf(50), BigDecimal.valueOf(30),
                        BigDecimal.valueOf(100), BigDecimal.valueOf(15)));
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.success(BigDecimal.valueOf(1500),
                BigDecimal.valueOf(50), BigDecimal.valueOf(30), BigDecimal.valueOf(100), BigDecimal.valueOf(15),
                1, ingredients));
        NutritionRequest request = new NutritionRequest(List.of(
                new NutritionIngredient("pizza", BigDecimal.valueOf(300), "g")), 1);
        ValidationResult result = service.validateNutrition(request);
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("CALORIES_TOO_HIGH");
    }

    @Test
    void nutritionIncomplete() {
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.partial(
                BigDecimal.valueOf(300), 1, List.of(), List.of("unknown"), List.of()));
        NutritionRequest request = new NutritionRequest(List.of(
                new NutritionIngredient("unknown", BigDecimal.valueOf(100), "g")), 1);
        ValidationResult result = service.validateNutrition(request);
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("NUTRITION_INCOMPLETE");
    }

    @Test
    void validStatusTransitions() {
        assertThat(service.validateDraftStatusTransition(DraftStatus.GENERATING, DraftStatus.VALIDATING).success()).isTrue();
        assertThat(service.validateDraftStatusTransition(DraftStatus.VALIDATING, DraftStatus.WAITING_APPROVAL).success()).isTrue();
        assertThat(service.validateDraftStatusTransition(DraftStatus.WAITING_APPROVAL, DraftStatus.APPROVED).success()).isTrue();
        assertThat(service.validateDraftStatusTransition(DraftStatus.APPROVED, DraftStatus.READY_TO_FILL).success()).isTrue();
        assertThat(service.validateDraftStatusTransition(DraftStatus.READY_TO_FILL, DraftStatus.WAITING_USER_PUBLISH).success()).isTrue();
        assertThat(service.validateDraftStatusTransition(DraftStatus.WAITING_USER_PUBLISH, DraftStatus.PUBLISHED).success()).isTrue();
    }

    @Test
    void invalidStatusTransition() {
        assertThat(service.validateDraftStatusTransition(DraftStatus.GENERATING, DraftStatus.PUBLISHED).success()).isFalse();
        assertThat(service.validateDraftStatusTransition(DraftStatus.PUBLISHED, DraftStatus.GENERATING).success()).isFalse();
        assertThat(service.validateDraftStatusTransition(DraftStatus.CANCELLED, DraftStatus.WAITING_APPROVAL).success()).isFalse();
    }

    @Test
    void errorStatusCanTransitionBackToGenerating() {
        assertThat(service.validateDraftStatusTransition(DraftStatus.VALIDATION_FAILED, DraftStatus.GENERATING).success()).isTrue();
        assertThat(service.validateDraftStatusTransition(DraftStatus.FILL_FAILED, DraftStatus.GENERATING).success()).isTrue();
        assertThat(service.validateDraftStatusTransition(DraftStatus.PUBLISH_FAILED, DraftStatus.GENERATING).success()).isTrue();
    }

    @Test
    void errorStatusCanTransitionToCancelled() {
        assertThat(service.validateDraftStatusTransition(DraftStatus.VALIDATION_FAILED, DraftStatus.CANCELLED).success()).isTrue();
        assertThat(service.validateDraftStatusTransition(DraftStatus.FILL_FAILED, DraftStatus.CANCELLED).success()).isTrue();
        assertThat(service.validateDraftStatusTransition(DraftStatus.PUBLISH_FAILED, DraftStatus.CANCELLED).success()).isTrue();
    }

    @Test
    void terminalStatusCannotTransition() {
        assertThat(service.isTerminalStatus(DraftStatus.PUBLISHED)).isTrue();
        assertThat(service.isTerminalStatus(DraftStatus.CANCELLED)).isTrue();
        assertThat(service.isTerminalStatus(DraftStatus.EXPIRED)).isTrue();
        assertThat(service.isTerminalStatus(DraftStatus.GENERATING)).isFalse();
    }

    @Test
    void validatesDishStepsArePresent() {
        OffsetDateTime now = OffsetDateTime.now();
        DailyContentPlanRecord plan = new DailyContentPlanRecord(1L, 1L, "2026-07-27",
                "标题", "正文", "[\"标签\"]", "封面", "[\"prompt1\"]", "[]", "[]", "{}",
                "", "", "", "[]", "", "12:00", "key", "GENERATED", now, now, now,
                "[]");
        when(dailyContentPlanRepository.findById(1L)).thenReturn(Optional.of(plan));
        List<ValidationItem> result = service.validateDailyContent(1L);
        assertThat(result.stream().anyMatch(v -> v.code().equals("DISH_STEPS_MISSING"))).isTrue();
    }

    @Test
    void passesWhenAllFieldsPresent() {
        OffsetDateTime now = OffsetDateTime.now();
        DailyContentPlanRecord plan = new DailyContentPlanRecord(1L, 1L, "2026-07-27",
                "标题", "正文", "[\"标签\"]", "封面", "[\"prompt1\"]", "[]", "[\"步骤1\"]",
                "{\"calories\":500}", "训练内容", "视频脚本", "配音稿", "[\"分镜1\"]", "", "12:00",
                "key", "GENERATED", now, now, now,
                "[{\"name\":\"鸡胸肉\",\"quantity\":200,\"unit\":\"g\"}]");
        when(dailyContentPlanRepository.findById(1L)).thenReturn(Optional.of(plan));
        List<ValidationItem> result = service.validateDailyContent(1L);
        assertThat(result.stream().anyMatch(v -> v.code().equals("DISH_STEPS_MISSING"))).isFalse();
    }
}
