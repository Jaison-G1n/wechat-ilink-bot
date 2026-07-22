package com.example.ilinkbot.tool;

import com.example.ilinkbot.model.weather.WeatherRequest;
import com.example.ilinkbot.model.weather.WeatherResult;
import com.example.ilinkbot.service.weather.WeatherService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** get_weather Function Calling 定义和执行入口。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeatherTool {

    public static final String NAME = "get_weather";

    private final WeatherService weatherService;
    private final ObjectMapper objectMapper;

    public List<Map<String, Object>> definitions() {
        return List.of(definition());
    }

    public boolean supports(String toolName) {
        return NAME.equals(toolName);
    }

    public String execute(String argumentsJson) {
        WeatherResult result;
        try {
            WeatherRequest request = objectMapper.readValue(
                    StringUtils.hasText(argumentsJson) ? argumentsJson : "{}",
                    WeatherRequest.class
            );
            result = weatherService.query(request);
        } catch (JsonProcessingException exception) {
            result = WeatherResult.failure("INVALID_TOOL_ARGUMENTS", "tool arguments must be valid JSON");
        } catch (RuntimeException exception) {
            log.warn("Weather tool execution failed exceptionType={}", exception.getClass().getSimpleName());
            log.debug("Weather tool execution failure detail", exception);
            result = WeatherResult.failure("WEATHER_INTERNAL_ERROR", "weather tool execution failed");
        }
        log.info("Weather tool execution result success={} errorCode={}",
                result.success(), StringUtils.hasText(result.errorCode()) ? result.errorCode() : "none");
        return toJson(result);
    }

    private Map<String, Object> definition() {
        Map<String, Object> location = new LinkedHashMap<>();
        location.put("type", "string");
        location.put("description", "城市或地区名称，例如南京、杭州市。必填。");

        Map<String, Object> date = new LinkedHashMap<>();
        date.put("type", "string");
        date.put("pattern", "^\\d{4}-\\d{2}-\\d{2}$");
        date.put("description", "查询日期，格式YYYY-MM-DD；省略时查询今天。仅支持今天和未来30天。");

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("location", location);
        properties.put("date", date);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", properties);
        parameters.put("required", List.of("location"));
        parameters.put("additionalProperties", false);

        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", NAME);
        function.put("description", "查询指定城市今天或未来日期的真实天气数据。最终自然语言表达由模型完成。");
        function.put("parameters", parameters);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    private String toJson(WeatherResult result) {
        try {
            return objectMapper.writeValueAsString(result);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("failed to serialize weather tool result", exception);
        }
    }
}
