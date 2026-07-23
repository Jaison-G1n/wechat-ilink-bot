package com.example.ilinkbot.model.weather;

/** 和风天气实时天气接口返回的主要观测字段。 */
public record CurrentWeather(
        String observedAt,
        String weather,
        String temperature,
        String feelsLike,
        String humidity,
        String windDirection,
        String windScale,
        String precipitation
) {
}
