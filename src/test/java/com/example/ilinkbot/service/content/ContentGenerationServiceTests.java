package com.example.ilinkbot.service.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import com.example.ilinkbot.exception.ContentException;
import com.example.ilinkbot.model.nutrition.IngredientNutrition;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.service.content.ContentGenerationService.AiParsedContent;
import com.example.ilinkbot.service.content.ContentGenerationService.GenerationResult;
import com.example.ilinkbot.service.content.ContentGenerationService.IngredientItem;
import com.example.ilinkbot.service.nutrition.NutritionService;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.ai.chat.client.ChatClient;

class ContentGenerationServiceTests {

    private final ChatClient chatClient = mock(ChatClient.class, withSettings().defaultAnswer(Answers.RETURNS_DEEP_STUBS));
    private final NutritionService nutritionService = mock();
    private ContentGenerationService service;

    private final OffsetDateTime now = OffsetDateTime.now();
    private final WeeklyPlanRecord weekly = new WeeklyPlanRecord(1L, 1L, "2026-07-27",
            "{\"meal\":\"test\"}", "{\"workout\":\"test\"}", "[\"周一·饮食\"]",
            "[]", "{}", null, "weekly_key", now, now, now);
    private final DailyContentPlanRecord daily = new DailyContentPlanRecord(42L, 1L, "2026-07-27",
            "", "", "[]", "", "[]", "[]", "[]", "{}", "", "", "", "[]", "", null,
            "daily_key", "DRAFT", now, now, now, "[]");

    @BeforeEach
    void setUp() {
        service = new ContentGenerationService(chatClient, nutritionService);
    }

    private void mockAiResponse(String json) {
        when(chatClient.prompt().user(anyString()).call().content()).thenReturn(json);
    }

    @Test
    void throwsWhenAiReturnsNull() {
        mockAiResponse(null);
        assertThatThrownBy(() -> service.generateFullContent(weekly, daily, "2026-07-27", null))
                .isInstanceOf(ContentException.class)
                .hasMessageContaining("AI returned empty response");
    }

    @Test
    void throwsWhenAiReturnsEmpty() {
        mockAiResponse("");
        assertThatThrownBy(() -> service.generateFullContent(weekly, daily, "2026-07-27", null))
                .isInstanceOf(ContentException.class)
                .hasMessageContaining("AI returned empty response");
    }

    @Test
    void parsesFullContentWithIngredients() {
        mockAiResponse("""
                {
                  "title": "今日减脂餐",
                  "body": "今天做了超级好吃的减脂餐",
                  "topicTags": ["减脂", "健康", "健身餐"],
                  "coverCopy": "减脂餐来了",
                  "imagePrompts": ["A healthy plate", "Cooking", "Final dish"],
                  "ingredients": [
                    {"name": "鸡胸肉", "quantity": 200, "unit": "g"},
                    {"name": "西兰花", "quantity": 100, "unit": "g"}
                  ],
                  "dishSteps": ["切鸡肉", "焯水", "翻炒"],
                  "nutritionSummary": "高蛋白低脂",
                  "workoutContent": "今日训练：力量训练",
                  "videoScript": "今天和大家分享一道减脂餐",
                  "voiceScript": "大家好，今天来做减脂餐",
                  "storyboard": ["开头", "中间", "结尾"],
                  "suggestedPublishTime": "12:00",
                  "riskWarnings": "无"
                }
                """);

        List<IngredientNutrition> nutritionIngredients = List.of(
                new IngredientNutrition("鸡胸肉", "鸡胸肉", "MEAT", BigDecimal.valueOf(200),
                        BigDecimal.valueOf(266), BigDecimal.valueOf(38.8), BigDecimal.valueOf(10),
                        BigDecimal.valueOf(5), BigDecimal.valueOf(0)));
        when(nutritionService.calculate(any())).thenReturn(
                NutritionResult.success(BigDecimal.valueOf(400), BigDecimal.valueOf(50),
                        BigDecimal.valueOf(20), BigDecimal.valueOf(30), BigDecimal.valueOf(5), 1,
                        nutritionIngredients));

        GenerationResult result = service.generateFullContent(weekly, daily, "2026-07-27", "饮食");
        assertThat(result.fieldsComplete()).isTrue();
        assertThat(result.missingFields()).isEmpty();
        assertThat(result.ingredientsJson()).isNotEqualTo("[]");
        assertThat(result.nutritionDataJson()).contains("totalCalories");

        AiParsedContent ai = result.content();
        assertThat(ai.title()).isEqualTo("今日减脂餐");
        assertThat(ai.body()).isEqualTo("今天做了超级好吃的减脂餐");
        assertThat(ai.topicTags()).contains("减脂", "健康", "健身餐");
        assertThat(ai.coverCopy()).isEqualTo("减脂餐来了");
        assertThat(ai.imagePrompts()).hasSize(3);
        assertThat(ai.ingredients()).hasSize(2);
        assertThat(ai.ingredients().getFirst().name()).isEqualTo("鸡胸肉");
        assertThat(ai.ingredients().getLast().name()).isEqualTo("西兰花");
        assertThat(ai.dishSteps()).contains("切鸡肉", "焯水", "翻炒");
        assertThat(ai.workoutContent()).isEqualTo("今日训练：力量训练");
        assertThat(ai.videoScript()).isEqualTo("今天和大家分享一道减脂餐");
        assertThat(ai.voiceScript()).isEqualTo("大家好，今天来做减脂餐");
        assertThat(ai.storyboard()).hasSize(3);
        assertThat(ai.suggestedPublishTime()).isEqualTo("12:00");
        assertThat(ai.riskWarnings()).isEmpty();
    }

    @Test
    void marksFieldsIncompleteWhenNutritionFails() {
        mockAiResponse("""
                {
                  "title": "今日减脂餐", "body": "今天做了超级好吃的减脂餐",
                  "topicTags": ["减脂", "健康"], "coverCopy": "减脂餐来了",
                  "imagePrompts": ["A healthy plate", "Cooking", "Final dish"],
                  "ingredients": [{"name": "未知食材", "quantity": 100, "unit": "g"}],
                  "dishSteps": ["步骤1"], "nutritionSummary": "测试",
                  "workoutContent": "训练内容", "videoScript": "视频脚本",
                  "voiceScript": "配音稿", "storyboard": ["分镜1"],
                  "suggestedPublishTime": "12:00", "riskWarnings": "无"
                }
                """);
        when(nutritionService.calculate(any())).thenReturn(
                NutritionResult.unavailable(List.of("未知食材"), List.of("未知食材")));

        GenerationResult result = service.generateFullContent(weekly, daily, "2026-07-27", null);
        assertThat(result.fieldsComplete()).isFalse();
        assertThat(result.missingFields()).contains("nutritionData");
    }

    @Test
    void marksFieldsIncompleteWhenIngredientsEmpty() {
        mockAiResponse("""
                {
                  "title": "今日减脂餐", "body": "正文",
                  "topicTags": ["减脂"], "coverCopy": "封面",
                  "imagePrompts": ["prompt1"], "ingredients": [],
                  "dishSteps": ["步骤1"], "nutritionSummary": "测试",
                  "workoutContent": "训练内容", "videoScript": "视频脚本",
                  "voiceScript": "配音稿", "storyboard": ["分镜1"],
                  "suggestedPublishTime": "12:00", "riskWarnings": "无"
                }
                """);
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.success(
                BigDecimal.valueOf(300), BigDecimal.valueOf(20), BigDecimal.valueOf(10),
                BigDecimal.valueOf(30), BigDecimal.valueOf(5), 1, List.of()));

        GenerationResult result = service.generateFullContent(weekly, daily, "2026-07-27", null);
        assertThat(result.fieldsComplete()).isFalse();
        assertThat(result.missingFields()).contains("ingredients");
    }

    @Test
    void parsesIngredientsWithBadEntries() {
        mockAiResponse("""
                {
                  "title": "标题", "body": "正文", "topicTags": ["标签"], "coverCopy": "封面",
                  "imagePrompts": ["p1"],
                  "ingredients": [
                    {"name": "鸡胸肉", "quantity": 200, "unit": "g"},
                    {"name": "", "quantity": 100, "unit": "g"},
                    {"name": "西兰花", "quantity": null, "unit": "g"},
                    null
                  ],
                  "dishSteps": ["步骤1"], "nutritionSummary": "测试",
                  "workoutContent": "训练", "videoScript": "脚本",
                  "voiceScript": "配音", "storyboard": ["分镜"],
                  "suggestedPublishTime": "12:00", "riskWarnings": "无"
                }
                """);
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.success(
                BigDecimal.valueOf(266), BigDecimal.valueOf(38.8), BigDecimal.valueOf(10),
                BigDecimal.valueOf(5), BigDecimal.valueOf(0), 1, List.of()));

        GenerationResult result = service.generateFullContent(weekly, daily, "2026-07-27", null);
        assertThat(result.content().ingredients()).hasSize(1);
        assertThat(result.content().ingredients().getFirst().name()).isEqualTo("鸡胸肉");
    }

    @Test
    void handlesMarkdownWrappedJson() {
        mockAiResponse("```json\n{\"title\": \"标题\", \"body\": \"正文\", \"topicTags\": [\"标签\"], "
                + "\"coverCopy\": \"封面\", \"imagePrompts\": [\"p1\"], "
                + "\"ingredients\": [{\"name\": \"鸡蛋\", \"quantity\": 2, \"unit\": \"个\"}], "
                + "\"dishSteps\": [\"步骤1\"], \"nutritionSummary\": \"测试\", "
                + "\"workoutContent\": \"训练\", \"videoScript\": \"脚本\", "
                + "\"voiceScript\": \"配音\", \"storyboard\": [\"分镜\"], "
                + "\"suggestedPublishTime\": \"12:00\", \"riskWarnings\": \"无\"}\n```");
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.success(
                BigDecimal.valueOf(144), BigDecimal.valueOf(13.3), BigDecimal.valueOf(8.8),
                BigDecimal.valueOf(2.8), BigDecimal.valueOf(0), 1, List.of()));

        GenerationResult result = service.generateFullContent(weekly, daily, "2026-07-27", null);
        assertThat(result.fieldsComplete()).isTrue();
        assertThat(result.content().title()).isEqualTo("标题");
        assertThat(result.content().ingredients()).hasSize(1);
        assertThat(result.content().ingredients().getFirst().name()).isEqualTo("鸡蛋");
    }

    @Test
    void usesIngredientsForNutritionCalculation() {
        mockAiResponse("""
                {
                  "title": "标题", "body": "正文", "topicTags": ["标签"], "coverCopy": "封面",
                  "imagePrompts": ["p1"],
                  "ingredients": [{"name": "鸡胸肉", "quantity": 200, "unit": "g"}],
                  "dishSteps": ["步骤1"], "nutritionSummary": "测试",
                  "workoutContent": "训练", "videoScript": "脚本",
                  "voiceScript": "配音", "storyboard": ["分镜"],
                  "suggestedPublishTime": "12:00", "riskWarnings": "无"
                }
                """);
        when(nutritionService.calculate(any())).thenReturn(NutritionResult.success(
                BigDecimal.valueOf(400), BigDecimal.valueOf(50),
                BigDecimal.valueOf(20), BigDecimal.valueOf(30), BigDecimal.valueOf(5), 1,
                List.of()));

        GenerationResult genResult = service.generateFullContent(weekly, daily, "2026-07-27", null);
        assertThat(genResult.fieldsComplete()).isTrue();
    }
}
