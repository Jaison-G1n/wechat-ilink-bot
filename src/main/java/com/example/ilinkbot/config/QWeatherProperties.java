package com.example.ilinkbot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "weather.qweather")
public class QWeatherProperties {


    private String apiKey;


    private String baseUrl;


}