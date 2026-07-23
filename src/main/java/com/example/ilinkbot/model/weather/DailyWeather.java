package com.example.ilinkbot.model.weather;

/** 单日天气摘要，同时用于未来预报和历史天气结果。 */
public record DailyWeather(
        String date,
        String weatherDay,
        String weatherNight,
        String minimumTemperatureCelsius,
        String maximumTemperatureCelsius,
        String humidityPercent,
        String precipitationMillimeters,
        String windDirection,
        String windScale
) {
}
