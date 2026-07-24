package com.example.ilinkbot.config;

import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** 为文件生成提供独立线程池，避免阻塞微信消息轮询线程。 */
@Configuration
public class FileGenerationAsyncConfig {

    @Bean(name = "fileGenerationExecutor")
    public ThreadPoolTaskExecutor fileGenerationExecutor(FileGenerationProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.getMaxConcurrentJobs());
        executor.setMaxPoolSize(properties.getMaxConcurrentJobs());
        executor.setQueueCapacity(properties.getQueueCapacity());
        executor.setThreadNamePrefix("file-generation-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.initialize();
        return executor;
    }
}
