package com.example.ilinkbot.tool;


import com.example.ilinkbot.config.QWeatherProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;



@Component
@RequiredArgsConstructor
public class WeatherTool {


    private final RestClient restClient;

    private final QWeatherProperties properties;



    @Tool(
            name="get_weather",
            description="根据城市locationId查询实时天气信息"
    )
    public String getWeather(
            String locationId
    ){

        return restClient
                .get()
                .uri(
                        properties.getBaseUrl()
                                + "/v7/weather/now"
                                + "?location="
                                + locationId
                                + "&key="
                                + properties.getApiKey()
                )
                .retrieve()
                .body(String.class);

    }

}