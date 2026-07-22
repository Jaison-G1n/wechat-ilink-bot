package com.example.ilinkbot.model.weather;

public record WeatherResult(
        boolean success,
        String location,
        String date,
        String weather,
        Double temperature,
        Double feelsLike,
        Double minimumTemperature,
        Double maximumTemperature,
        Integer humidity,
        Integer precipitationProbability,
        Double windSpeed,
        String errorCode,
        String errorMessage
) {

    public static WeatherResult success(
            String location,
            String date,
            String weather,
            Double temperature,
            Double feelsLike,
            Double minimumTemperature,
            Double maximumTemperature,
            Integer humidity,
            Integer precipitationProbability,
            Double windSpeed
    ) {
        return new WeatherResult(
                true,
                location,
                date,
                weather,
                temperature,
                feelsLike,
                minimumTemperature,
                maximumTemperature,
                humidity,
                precipitationProbability,
                windSpeed,
                null,
                null
        );
    }

    public static WeatherResult failure(String errorCode, String errorMessage) {
        return failure(null, null, errorCode, errorMessage);
    }

    public static WeatherResult failure(String location, String date, String errorCode, String errorMessage) {
        return new WeatherResult(
                false,
                location,
                date,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                errorCode,
                errorMessage
        );
    }
}
