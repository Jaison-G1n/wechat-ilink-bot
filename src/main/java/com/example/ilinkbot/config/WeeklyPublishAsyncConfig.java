package com.example.ilinkbot.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 周计划确认后的七天内容生成和发布使用独立后台线程。 */
@Configuration
public class WeeklyPublishAsyncConfig {

    @Bean(name = "weeklyPublishExecutor", destroyMethod = "shutdown")
    ExecutorService weeklyPublishExecutor() {
        ThreadFactory factory = Thread.ofPlatform().name("weekly-publish-", 0).factory();
        return Executors.newFixedThreadPool(2, factory);
    }
}
