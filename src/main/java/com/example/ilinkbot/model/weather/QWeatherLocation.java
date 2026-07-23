package com.example.ilinkbot.model.weather;

/** 和风天气城市搜索返回的地点信息。 */
public record QWeatherLocation(
        String locationId,
        String name,
        String administrativeArea,
        String country
) {
}
