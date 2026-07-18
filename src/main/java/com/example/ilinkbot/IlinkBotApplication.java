package com.example.ilinkbot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Spring Boot 启动入口；业务组件的创建和生命周期由 Spring 容器负责。 */
@SpringBootApplication(scanBasePackages = "com.example.ilinkbot")
public class IlinkBotApplication {

    /** 启动 Spring Boot 容器，并触发 Bean 创建及 WechatBotRunner 执行。 */
    public static void main(String[] args) {
        SpringApplication.run(IlinkBotApplication.class, args);
    }
}
