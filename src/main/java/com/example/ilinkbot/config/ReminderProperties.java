package com.example.ilinkbot.config;

import java.nio.file.Path;
import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "reminder")
public class ReminderProperties {

    private boolean enabled = true;
    private Duration scanInterval = Duration.ofSeconds(60);
    private Duration processingTimeout = Duration.ofMinutes(5);
    private Duration shutdownTimeout = Duration.ofSeconds(30);
    private int schedulerPoolSize = 1;
    private boolean legacyImportEnabled = true;
    private Path legacyDbPath = Path.of("./reminder.db");
    private int batchSize = 50;
}
