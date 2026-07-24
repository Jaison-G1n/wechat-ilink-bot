package com.example.ilinkbot.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class LoggingConfigurationTests {

    @Test
    void consoleAppenderUsesUtf8InsteadOfTheWindowsDefaultCharset() throws Exception {
        String configuration = new ClassPathResource("logback-spring.xml")
                .getContentAsString(StandardCharsets.UTF_8);

        assertThat(configuration).contains("<charset>UTF-8</charset>");
    }
}
