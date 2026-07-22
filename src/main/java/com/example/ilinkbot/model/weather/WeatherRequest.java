package com.example.ilinkbot.model.weather;

public record WeatherRequest(
        String location,
        String date
) {
}
