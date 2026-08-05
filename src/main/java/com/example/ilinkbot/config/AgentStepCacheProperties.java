package com.example.ilinkbot.config;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "agent-step-cache")
public class AgentStepCacheProperties {

    private boolean enabled = true;

    private Duration defaultTtl = Duration.ofSeconds(120);

    private Duration maxTtl = Duration.ofMinutes(5);

    /** 指纹 HMAC 密钥：生产环境必须配置，测试使用默认测试密钥。 */
    private String hmacKey = "dev-test-hmac-key";

    private int maxResultBytes = 16 * 1024;

    private int maxInlineResultBytes = 8 * 1024;

    private int maxArgumentBytes = 4 * 1024;

    private int maxRedactedErrorLength = 500;

    private Duration singleFlightWait = Duration.ofSeconds(2);

    /** toolName -> TTL 覆盖 */
    private Map<String, Duration> toolTtls = new LinkedHashMap<>();

    /** toolName -> 策略覆盖（READ / DETERMINISTIC_CALCULATION / GENERATE / WRITE / DELETE / APPROVE / PUBLISH） */
    private Map<String, String> cachePolicyOverrides = new LinkedHashMap<>();
}
