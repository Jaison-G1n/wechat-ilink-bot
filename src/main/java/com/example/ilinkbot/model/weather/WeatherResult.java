package com.example.ilinkbot.model.weather;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 天气工具返回给模型的结构化数据，不包含聊天话术。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WeatherResult(
        boolean success,
        String location,
        String administrativeArea,
        String date,
        String observedAt,
        String weather,
        String temperatureCelsius,
        String feelsLikeCelsius,
        String minimumTemperatureCelsius,
        String maximumTemperatureCelsius,
        String humidityPercent,
        String windDirection,
        String windScale,
        String precipitationMillimeters,
        String errorCode,
        String errorMessage
) {

    public static WeatherResult current(
            String location,
            String administrativeArea,
            String date,
            String observedAt,
            String weather,
            String temperature,
            String feelsLike,
            String humidity,
            String windDirection,
            String windScale,
            String precipitation
    ) {
        return new WeatherResult(
                true, location, administrativeArea, date, observedAt, weather,
                temperature, feelsLike, null, null, humidity, windDirection,
                windScale, precipitation, null, null
        );
    }

    public static WeatherResult forecast(
            String location,
            String administrativeArea,
            String date,
            String weather,
            String minimumTemperature,
            String maximumTemperature,
            String humidity,
            String windDirection,
            String windScale,
            String precipitation
    ) {
        return new WeatherResult(
                true, location, administrativeArea, date, null, weather,
                null, null, minimumTemperature, maximumTemperature, humidity,
                windDirection, windScale, precipitation, null, null
        );
    }

    public static WeatherResult failure(String errorCode, String errorMessage) {
        return new WeatherResult(
                false, null, null, null, null, null, null, null,
                null, null, null, null, null, null, errorCode, errorMessage
        );
    }
}
