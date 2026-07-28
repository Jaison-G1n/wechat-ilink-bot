package com.example.ilinkbot.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.energy.ActivityLevel;
import com.example.ilinkbot.model.energy.BiologicalSex;
import com.example.ilinkbot.model.energy.EnergyGoal;
import com.example.ilinkbot.model.energy.EnergyInRequest;
import com.example.ilinkbot.model.energy.EnergyInResult;
import com.example.ilinkbot.service.energy.EnergyInService;
import com.example.ilinkbot.tools.health.EnergyInTool;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;

class EnergyInToolTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void exposesOnlySixEnergyParametersInSpringAiSchema() throws Exception {
        ToolCallback callback = callback(new EnergyInTool(mock(EnergyInService.class)));
        JsonNode schema = objectMapper.readTree(callback.getToolDefinition().inputSchema());

        assertThat(callback.getToolDefinition().name()).isEqualTo(EnergyInTool.NAME);
        assertThat(schema.path("properties").fieldNames()).toIterable()
                .containsExactlyInAnyOrder("sex", "ageYears", "heightCm", "weightKg", "activityLevel", "goal");
        assertThat(schema.toString()).doesNotContain("userId");
    }

    @Test
    void delegatesSixStructuredArgumentsToService() throws Exception {
        EnergyInService service = mock(EnergyInService.class);
        EnergyInRequest request = new EnergyInRequest(BiologicalSex.MALE, new BigDecimal("25"), new BigDecimal("175"),
                new BigDecimal("70"), ActivityLevel.LIGHTLY_ACTIVE, EnergyGoal.FAT_LOSS);
        EnergyInResult expected = EnergyInResult.success("MIFFLIN_ST_JEOR", new BigDecimal("1674"), new BigDecimal("1.375"),
                new BigDecimal("2302"), EnergyGoal.FAT_LOSS, new BigDecimal("-500"), new BigDecimal("1802"), List.of());
        when(service.calculate(request)).thenReturn(expected);

        JsonNode result = objectMapper.readTree(callback(new EnergyInTool(service)).call("""
                {"sex":"MALE","ageYears":25,"heightCm":175,"weightKg":70,
                "activityLevel":"LIGHTLY_ACTIVE","goal":"FAT_LOSS"}
                """));

        assertThat(result.path("success").asBoolean()).isTrue();
        assertThat(result.path("targetIntakeKcal").decimalValue()).isEqualByComparingTo("1802");
        verify(service).calculate(request);
    }

    /** 从真实 EnergyInTool 对象生成 Spring AI 回调。 */
    private ToolCallback callback(EnergyInTool tool) {
        return MethodToolCallbackProvider.builder().toolObjects(tool).build().getToolCallbacks()[0];
    }
}
