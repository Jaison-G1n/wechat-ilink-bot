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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeatherToolTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void definitionExposesStrictGetWeatherSchema() {
        WeatherTool tool = new WeatherTool(mock(WeatherService.class), objectMapper);

        List<Map<String, Object>> definitions = tool.definitions();
        Map<String, Object> function = cast(definitions.getFirst().get("function"));
        Map<String, Object> parameters = cast(function.get("parameters"));
        Map<String, Object> properties = cast(parameters.get("properties"));

        assertThat(definitions).hasSize(1);
        assertThat(function.get("name")).isEqualTo("get_weather");
        assertThat(cast(properties.get("location")).get("type")).isEqualTo("string");
        assertThat(cast(properties.get("date")).get("pattern")).isEqualTo("^\\d{4}-\\d{2}-\\d{2}$");
        assertThat(parameters.get("required")).isEqualTo(List.of("location"));
        assertThat(parameters.get("additionalProperties")).isEqualTo(false);
    }

    @Test
    void executesValidRequestAndSerializesStructuredResult() throws Exception {
        WeatherService service = mock(WeatherService.class);
        WeatherResult result = WeatherResult.current(
                "南京", "江苏", "2026-07-22", "2026-07-22T16:00+08:00",
                "多云", "31", "34", "70", "东南风", "3", "0.0");
        when(service.query(new WeatherRequest("南京", "2026-07-22"))).thenReturn(result);
        WeatherTool tool = new WeatherTool(service, objectMapper);

        String json = tool.execute("{\"location\":\"南京\",\"date\":\"2026-07-22\"}");
        JsonNode root = objectMapper.readTree(json);

        assertThat(root.path("success").asBoolean()).isTrue();
        assertThat(root.path("weather").asText()).isEqualTo("多云");
        verify(service).query(new WeatherRequest("南京", "2026-07-22"));
    }

    @Test
    void returnsStructuredInvalidArgumentsForMalformedAndUnknownProperties() throws Exception {
        WeatherTool tool = new WeatherTool(mock(WeatherService.class), objectMapper);

        JsonNode malformed = objectMapper.readTree(tool.execute("{"));
        JsonNode extra = objectMapper.readTree(tool.execute("{\"location\":\"南京\",\"extra\":true}"));

        assertThat(malformed.path("errorCode").asText()).isEqualTo("INVALID_TOOL_ARGUMENTS");
        assertThat(extra.path("errorCode").asText()).isEqualTo("INVALID_TOOL_ARGUMENTS");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> cast(Object value) {
        return (Map<String, Object>) value;
    }
}
