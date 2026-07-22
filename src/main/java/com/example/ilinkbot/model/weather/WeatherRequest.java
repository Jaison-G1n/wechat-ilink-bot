package com.example.ilinkbot.model.weather;

/** get_weather Function Calling 参数。date 为空时表示今天。 */
public record WeatherRequest(String location, String date) {
}
