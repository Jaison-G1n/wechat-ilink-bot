package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Reads the local xiaohongshu-mcp connection settings from the .env file. */
@Data
@ConfigurationProperties(prefix = "xiaohongshu.mcp")
public class XiaohongshuMcpProperties {

    private boolean enabled;
    private String url = "http://localhost:18060/mcp";
    private String mediaDirectory = "./data/xiaohongshu-media";
    private Duration requestTimeout = Duration.ofSeconds(300);
    private String publishToolName = "publish_content";
    private long maxImageBytes = 20 * 1024 * 1024;
}
