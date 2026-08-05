package com.example.ilinkbot.service.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import com.example.ilinkbot.knowledge.KnowledgeCitation;
import com.example.ilinkbot.knowledge.KnowledgeContext;
import com.example.ilinkbot.knowledge.KnowledgeQuery;
import com.example.ilinkbot.knowledge.KnowledgeRetriever;
import com.example.ilinkbot.service.content.ContentGenerationService.GenerationResult;
import com.example.ilinkbot.service.nutrition.NutritionService;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;

class ContentGenerationServiceKnowledgeTests {

    private final ChatClient chatClient = mock(ChatClient.class);
    private final ChatClient.ChatClientRequestSpec requestSpec =
            mock(ChatClient.ChatClientRequestSpec.class);
    private final ChatClient.CallResponseSpec callSpec = mock(ChatClient.CallResponseSpec.class);
    private final NutritionService nutritionService = mock(NutritionService.class);
    private final KnowledgeRetriever knowledgeRetriever = mock(KnowledgeRetriever.class);

    private ContentGenerationService service;

    @BeforeEach
    void setUp() {
        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);
        when(callSpec.content()).thenReturn(validJson());
        service = new ContentGenerationService(chatClient, nutritionService, knowledgeRetriever);
    }

    @Test
    void promptIncludesKnowledgeRulesWhenRetrievalSucceeds() {
        when(knowledgeRetriever.retrieve(any())).thenAnswer(invocation -> {
            KnowledgeQuery query = invocation.getArgument(0);
            return new KnowledgeContext(false, List.of(),
                    List.of(new KnowledgeCitation(1, 1, query.knowledgePackage().name(),
                            query.knowledgePackage().name(), "规则片段-" + query.knowledgePackage())),
                    query);
        });

        GenerationResult result = service.generateFullContent(
                singleNoteWeeklyPlan(), dailyPlan(), "2026-08-05", null);

        assertThat(result.fieldsComplete()).isTrue();
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(requestSpec).user(captor.capture());
        String prompt = captor.getValue();
        assertThat(prompt).contains("【创作规范（必须遵守）】");
        assertThat(prompt).contains("规则片段-BRAND_VOICE");
        assertThat(prompt).contains("规则片段-XIAOHONGSHU_CONTENT");
        assertThat(prompt).contains("规则片段-HEALTH_SAFETY");
    }

    @Test
    void retrievalFailureDegradesWithoutBreakingGeneration() {
        when(knowledgeRetriever.retrieve(any())).thenThrow(new RuntimeException("knowledge down"));

        GenerationResult result = service.generateFullContent(
                singleNoteWeeklyPlan(), dailyPlan(), "2026-08-05", null);

        assertThat(result.fieldsComplete()).isTrue();
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(requestSpec).user(captor.capture());
        assertThat(captor.getValue()).doesNotContain("【创作规范（必须遵守）】");
    }

    @Test
    void emptyRetrievalDegradesWithoutBreakingGeneration() {
        when(knowledgeRetriever.retrieve(any())).thenAnswer(invocation -> {
            KnowledgeQuery query = invocation.getArgument(0);
            return KnowledgeContext.empty(query);
        });

        GenerationResult result = service.generateFullContent(
                singleNoteWeeklyPlan(), dailyPlan(), "2026-08-05", null);

        assertThat(result.fieldsComplete()).isTrue();
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(requestSpec).user(captor.capture());
        assertThat(captor.getValue()).doesNotContain("【创作规范（必须遵守）】");
    }

    private WeeklyPlanRecord singleNoteWeeklyPlan() {
        return new WeeklyPlanRecord(
                1L, 1L, "2026-08-05", "{\"testTopic\":\"减脂早餐\"}", "{}", "[]", "[]",
                "{}", null, "single-test", OffsetDateTime.now(),
                OffsetDateTime.now(), OffsetDateTime.now());
    }

    private DailyContentPlanRecord dailyPlan() {
        return new DailyContentPlanRecord(
                1L, 1L, "2026-08-05", null, null, "[]", null, "[]", "[]", "[]",
                "{}", null, null, null, "[]", null, null, "single-test", "GENERATING",
                OffsetDateTime.now(), OffsetDateTime.now(), OffsetDateTime.now());
    }

    private String validJson() {
        return """
                {"title":"减脂早餐打卡","body":"今天做了减脂早餐，简单又满足","topicTags":["减脂","早餐"],
                 "coverCopy":"减脂早餐","imagePrompts":["breakfast plate"],"dishSteps":["步骤1"],
                 "nutritionSummary":"营养均衡","workoutContent":"","videoScript":"","voiceScript":"",
                 "storyboard":[],"suggestedPublishTime":"08:00","riskWarnings":"无"}
                """;
    }
}
