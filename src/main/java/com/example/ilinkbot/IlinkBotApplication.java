package com.example.ilinkbot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class IlinkBotApplication {

    public static void main(String[] args) {
        SpringApplication.run(IlinkBotApplication.class, args);
    }
}
