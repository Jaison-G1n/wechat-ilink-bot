package com.example.ilinkbot.tool;

import com.example.ilinkbot.model.weather.WeatherRequest;
import com.example.ilinkbot.model.weather.WeatherResult;
import com.example.ilinkbot.service.weather.WeatherService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class WeatherTool {

    public static final String NAME = "get_weather";

    private final WeatherService weatherService;

    @Tool(name = NAME, description = "查询指定城市、区县或地点今天或未来7天内的天气事实数据。")
    public WeatherResult getWeather(
            @ToolParam(description = "城市、区县或地点名称，例如南京、杭州、南京仙林") String location,
            @ToolParam(required = false, description = "查询日期，格式为YYYY-MM-DD；省略时查询当地今天") String date
    ) {
        WeatherResult result;
        try {
            result = weatherService.query(new WeatherRequest(location, date));
        } catch (RuntimeException exception) {
            log.warn("Weather tool execution failed exceptionType={}", exception.getClass().getSimpleName());
            log.debug("Weather tool execution failure detail", exception);
            result = WeatherResult.failure(location, date, "WEATHER_INTERNAL_ERROR", "weather tool execution failed");
        }
        log.info(
                "Spring AI weather tool completed success={} errorCode={}",
                result.success(),
                StringUtils.hasText(result.errorCode()) ? result.errorCode() : "none"
        );
        return result;
    }
}
