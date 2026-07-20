package com.example.ilinkbot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Spring Boot �����ڣ�ҵ������Ĵ��������������� Spring ��������??*/
@SpringBootApplication(scanBasePackages = "com.example.ilinkbot")
public class IlinkBotApplication {

    /** ��� Spring Boot ������������ Bean ����??WechatBotRunner ִ��??*/
    public static void main(String[] args) {
        SpringApplication.run(IlinkBotApplication.class, args);
    }
}


