package com.example.ilinkbot.model.weather;

import java.util.List;

/** 返回给大模型的逐日天气工具结果。 */
public record DailyWeatherToolResult(
        boolean success,
        String city,
        String administrativeArea,
        String queryType,
        List<DailyWeather> days,
        String message
) {

    /** 创建未来或历史天气查询的成功结果。 */
    public static DailyWeatherToolResult success(
            QWeatherLocation location,
            String queryType,
            List<DailyWeather> days
    ) {
        return new DailyWeatherToolResult(
                true,
                location.name(),
                location.administrativeArea(),
                queryType,
                List.copyOf(days),
                "查询成功"
        );
    }

    /** 创建可直接交给大模型说明的失败结果。 */
    public static DailyWeatherToolResult failure(String queryType, String message) {
        return new DailyWeatherToolResult(false, null, null, queryType, List.of(), message);
    }
}
