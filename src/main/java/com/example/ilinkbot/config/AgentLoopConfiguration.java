package com.example.ilinkbot.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AgentLoopConfiguration {

    @Bean(name = "agentLoopExecutor", destroyMethod = "shutdown")
    ExecutorService agentLoopExecutor() {
        ThreadFactory factory = Thread.ofPlatform().name("agent-loop-", 0).factory();
        return Executors.newFixedThreadPool(4, factory);
    }
}
