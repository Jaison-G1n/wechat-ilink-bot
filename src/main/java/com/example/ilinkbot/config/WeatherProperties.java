package com.example.ilinkbot.config;


import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;


@Data
@Component
@ConfigurationProperties(prefix = "weather")
public class WeatherProperties {


    /**
     * 和风天气API Key
     */
    private String apiKey;


    /**
     * API地址
     */
    private String baseUrl =
            "https://devapi.qweather.com";

}