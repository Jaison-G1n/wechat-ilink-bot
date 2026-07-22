package com.example.ilinkbot.service.location;


import org.springframework.stereotype.Service;


import java.util.Map;


@Service
public class CityCodeService {


    /**
     * 城市名称 -> 和风locationId
     *
     * 后续可以替换成数据库
     */
    private static final Map<String,String> CITY_MAP =
            Map.of(
                    "南京","101190101",
                    "上海","101020100",
                    "北京","101010100",
                    "广州","101280101",
                    "深圳","101280601",
                    "杭州","101210101"
            );



    public String getCityId(
            String cityName
    ){


        String cityId =
                CITY_MAP.get(cityName);



        if(cityId == null){

            throw new RuntimeException(
                    "暂不支持该城市"
            );
        }


        return cityId;

    }

}