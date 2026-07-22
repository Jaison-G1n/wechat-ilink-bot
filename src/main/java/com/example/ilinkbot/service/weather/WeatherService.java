package com.example.ilinkbot.service.weather;


import com.example.ilinkbot.config.WeatherProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;


@Service
@RequiredArgsConstructor
public class WeatherService {


    private final WeatherProperties properties;


    private final RestTemplate restTemplate =
            new RestTemplate();



    /**
     * 查询实时天气
     */
    public String getWeather(
            String cityId
    ){


        String url =
                properties.getBaseUrl()
                        +
                        "/v7/weather/now"
                        +
                        "?location="
                        + cityId
                        +
                        "&key="
                        + properties.getApiKey();



        return restTemplate
                .getForObject(
                        url,
                        String.class
                );

    }

}
