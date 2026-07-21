package com.example.ilinkbot.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class AudioAsyncConfig {

    @Bean
    public ThreadPoolTaskExecutor audioProcessingExecutor(AudioProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.getMaxConcurrentJobs());
        executor.setMaxPoolSize(properties.getMaxConcurrentJobs());
        executor.setQueueCapacity(properties.getQueueCapacity());
        executor.setThreadNamePrefix("audio-processing-");
        executor.initialize();
        return executor;
    }
}
