package com.example.ilinkbot.tool;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class CityCodeTool {


    private static final Map<String,String> CITY_MAP =
            Map.of(
                    "南京","101190101",
                    "北京","101010100",
                    "上海","101020100",
                    "杭州","101210101"
            );


    @Tool(description = "根据城市名称查询和风天气城市代码")
    public String getCityCode(
            String city
    ){

        return CITY_MAP.getOrDefault(
                city,
                ""
        );
    }

}
