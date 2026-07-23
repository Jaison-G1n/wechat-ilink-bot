package com.example.ilinkbot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "storage.media")
public class MediaStorageProperties {

    private String rootDirectory = "./data/media";
    private long maxImageBytes = 20 * 1024 * 1024;
    private long maxAudioBytes = 50 * 1024 * 1024;

    private long maxVideoBytes = 30 * 1024 * 1024;
    private long maxFileBytes = 20 * 1024 * 1024;
}
