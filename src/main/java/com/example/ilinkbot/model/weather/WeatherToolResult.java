package com.example.ilinkbot.model.weather;

/** 返回给大模型的结构化实时天气结果。 */
public record WeatherToolResult(
        boolean success,
        String city,
        String administrativeArea,
        String observedAt,
        String weather,
        String temperatureCelsius,
        String feelsLikeCelsius,
        String humidityPercent,
        String windDirection,
        String windScale,
        String precipitationMillimeters,
        String message
) {

    /** 创建实时天气查询的成功结果。 */
    public static WeatherToolResult success(QWeatherLocation location, CurrentWeather weather) {
        return new WeatherToolResult(
                true, location.name(), location.administrativeArea(), weather.observedAt(),
                weather.weather(), weather.temperature(), weather.feelsLike(), weather.humidity(),
                weather.windDirection(), weather.windScale(), weather.precipitation(), "查询成功"
        );
    }

    /** 创建可由大模型直接向用户说明的失败结果。 */
    public static WeatherToolResult failure(String message) {
        return new WeatherToolResult(false, null, null, null, null, null, null, null, null, null, null, message);
    }
}
