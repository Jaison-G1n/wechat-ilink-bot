package com.example.ilinkbot.tool;

import com.example.ilinkbot.model.weather.DailyWeatherToolResult;
import com.example.ilinkbot.model.weather.WeatherToolResult;
import com.example.ilinkbot.service.weather.WeatherService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/** 暴露给大模型的只读天气查询工具集合。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeatherTools {

    private final WeatherService weatherService;

    /** 查询当前实时天气。 */
    @Tool(description = "查询中国城市当前的真实天气。仅用于当前、现在、此刻的天气问题；不要用于明天、未来或过去的天气。")
    public WeatherToolResult getCurrentWeather(
            @ToolParam(description = "城市名称，例如杭州、北京市、苏州") String city
    ) {
        log.info("流程=天气工具 步骤=大模型调用实时天气工具 城市={}", city);
        return weatherService.getCurrentWeather(city);
    }

    /** 查询未来逐日天气预报。 */
    @Tool(description = "查询中国城市未来逐日天气预报。用户询问明天、后天、未来几天或未来天气时调用。days 必须选择能覆盖目标日期的 3、7、10、15、30 之一。")
    public DailyWeatherToolResult getWeatherForecast(
            @ToolParam(description = "城市名称，例如杭州、北京市、苏州") String city,
            @ToolParam(description = "预报天数，只能是 3、7、10、15、30") int days
    ) {
        log.info("流程=天气工具 步骤=大模型调用未来天气工具 城市={} 天数={}", city, days);
        return weatherService.getForecast(city, days);
    }

    /** 查询最近十天内某一天的历史天气。 */
    @Tool(description = "查询中国城市过去某一天的历史天气。仅支持最近 10 天且不含今天；date 可以是昨天、前天或 yyyy-MM-dd。")
    public DailyWeatherToolResult getHistoricalWeather(
            @ToolParam(description = "城市名称，例如杭州、北京市、苏州") String city,
            @ToolParam(description = "历史日期，例如昨天、前天或 2026-07-21") String date
    ) {
        log.info("流程=天气工具 步骤=大模型调用历史天气工具 城市={} 日期={}", city, date);
        return weatherService.getHistoricalWeather(city, date);
    }
}
