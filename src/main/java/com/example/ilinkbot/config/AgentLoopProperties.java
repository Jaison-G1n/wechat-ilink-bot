package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "llm.agent-executor")
public class AgentLoopProperties {

    private int corePoolSize = 4;

    private int maxPoolSize = 4;

    private int queueCapacity = 32;

    private Duration keepAlive = Duration.ofSeconds(30);

    private Duration shutdownTimeout = Duration.ofSeconds(10);
}
