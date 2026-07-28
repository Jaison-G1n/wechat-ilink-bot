package com.example.ilinkbot.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.nutrition.NutritionIngredient;
import com.example.ilinkbot.model.nutrition.NutritionRequest;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.service.nutrition.NutritionService;
import com.example.ilinkbot.tools.health.NutritionTool;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;

class NutritionToolTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void exposesSpringAiSchema() throws Exception {
        ToolCallback callback = callback(new NutritionTool(mock(NutritionService.class)));
        JsonNode schema = objectMapper.readTree(callback.getToolDefinition().inputSchema());

        assertThat(callback.getToolDefinition().name()).isEqualTo(NutritionTool.NAME);
        assertThat(schema.path("properties").has("ingredients")).isTrue();
        assertThat(schema.path("properties").has("servings")).isTrue();
        assertThat(schema.path("required").toString()).contains("ingredients").doesNotContain("servings");
        assertThat(schema.toString()).doesNotContain("userId");
    }

    @Test
    void delegatesStructuredArgumentsToService() throws Exception {
        NutritionService service = mock(NutritionService.class);
        NutritionRequest request = new NutritionRequest(
                List.of(new NutritionIngredient("鸡胸肉", new BigDecimal("200"), "g")), 2);
        NutritionResult expected = NutritionResult.success(
                new BigDecimal("266"), new BigDecimal("38.8"), new BigDecimal("10"),
                new BigDecimal("5"), BigDecimal.ZERO, 2, List.of());
        when(service.calculate(request)).thenReturn(expected);

        JsonNode result = objectMapper.readTree(callback(new NutritionTool(service)).call("""
                {"ingredients":[{"name":"鸡胸肉","quantity":200,"unit":"g"}],"servings":2}
                """));

        assertThat(result.path("success").asBoolean()).isTrue();
        assertThat(result.path("caloriesPerServing").decimalValue()).isEqualByComparingTo("133.00");
        verify(service).calculate(request);
    }

    /** 从真实 NutritionTool 对象生成 Spring AI 回调。 */
    private ToolCallback callback(NutritionTool tool) {
        return MethodToolCallbackProvider.builder().toolObjects(tool).build().getToolCallbacks()[0];
    }
}
