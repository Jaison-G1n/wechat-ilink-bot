package com.example.ilinkbot.tool.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.weather.WeatherRequest;
import com.example.ilinkbot.model.weather.WeatherResult;
import com.example.ilinkbot.service.weather.WeatherService;
import com.example.ilinkbot.tool.WeatherTool;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class WeatherToolTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void springAiGeneratesSchemaForTeammateWeatherService() throws Exception {
        ToolCallback callback = callback(new WeatherTool(mock(WeatherService.class)));
        JsonNode schema = objectMapper.readTree(callback.getToolDefinition().inputSchema());

        assertThat(callback.getToolDefinition().name()).isEqualTo(WeatherTool.NAME);
        assertThat(callback.getToolDefinition().description()).contains("未来30天");
        assertThat(schema.path("properties").has("location")).isTrue();
        assertThat(schema.path("properties").has("date")).isTrue();
        assertThat(schema.path("required").toString()).contains("location").doesNotContain("date");
    }

    @Test
    void springAiCallbackDelegatesToTeammateWeatherService(CapturedOutput output) throws Exception {
        WeatherService weatherService = mock(WeatherService.class);
        WeatherResult expected = WeatherResult.current(
                "南京", "江苏", "2026-07-22", "2026-07-22T16:00+08:00",
                "多云", "31", "34", "70", "东南风", "3", "0.0"
        );
        when(weatherService.query(new WeatherRequest("南京", "2026-07-22"))).thenReturn(expected);

        String json = callback(new WeatherTool(weatherService))
                .call("{\"location\":\"南京\",\"date\":\"2026-07-22\"}");
        JsonNode root = objectMapper.readTree(json);

        assertThat(root.path("success").asBoolean()).isTrue();
        assertThat(root.path("weather").asText()).isEqualTo("多云");
        verify(weatherService).query(new WeatherRequest("南京", "2026-07-22"));
        assertThat(output).contains("Spring AI weather tool completed success=true errorCode=none");
        assertThat(output).doesNotContain("南京");
    }

    @Test
    void runtimeFailureReturnsStructuredResult() throws Exception {
        WeatherService weatherService = mock(WeatherService.class);
        when(weatherService.query(new WeatherRequest("南京", null)))
                .thenThrow(new IllegalStateException("secret"));

        JsonNode root = objectMapper.readTree(
                callback(new WeatherTool(weatherService)).call("{\"location\":\"南京\"}")
        );

        assertThat(root.path("success").asBoolean()).isFalse();
        assertThat(root.path("errorCode").asText()).isEqualTo("WEATHER_INTERNAL_ERROR");
    }

    private ToolCallback callback(WeatherTool tool) {
        return MethodToolCallbackProvider.builder().toolObjects(tool).build().getToolCallbacks()[0];
    }
}
