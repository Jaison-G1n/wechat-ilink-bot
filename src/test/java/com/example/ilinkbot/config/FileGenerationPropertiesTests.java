package com.example.ilinkbot.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

class FileGenerationPropertiesTests {

    @Test
    void bindsPdfFontPathFromEnvironmentThroughApplicationYaml() throws Exception {
        String configuredPath = "C:/Windows/Fonts/msyh.ttc";
        MockEnvironment environment = new MockEnvironment()
                .withProperty("FILE_PDF_FONT_PATH", configuredPath);
        new YamlPropertySourceLoader()
                .load("application.yml", new ClassPathResource("application.yml"))
                .forEach(environment.getPropertySources()::addLast);

        FileGenerationProperties properties = Binder.get(environment)
                .bind("file-generation", FileGenerationProperties.class)
                .orElseThrow(() -> new AssertionError("file-generation configuration was not bound"));

        assertThat(properties.getPdfFontPath()).isEqualTo(configuredPath);
        assertThat(properties.resolvedPdfFontPath()).isEqualTo(java.nio.file.Path.of(configuredPath));
    }
}
