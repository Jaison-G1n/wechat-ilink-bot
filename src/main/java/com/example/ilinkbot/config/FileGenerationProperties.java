package com.example.ilinkbot.config;

import java.nio.file.Path;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/** 文件生成的开关、大小限制、PDF 字体和异步队列配置。 */
@Data
@ConfigurationProperties(prefix = "file-generation")
public class FileGenerationProperties {

    private boolean enabled = true;
    private long maxFileBytes = 20 * 1024 * 1024;
    private int maxRequestLength = 4000;
    private String pdfFontPath;
    private int maxConcurrentJobs = 1;
    private int queueCapacity = 10;

    /** 返回配置的字体路径；未配置时返回 null。 */
    public Path resolvedPdfFontPath() {
        return StringUtils.hasText(pdfFontPath) ? Path.of(pdfFontPath.trim()).toAbsolutePath().normalize() : null;
    }
}
