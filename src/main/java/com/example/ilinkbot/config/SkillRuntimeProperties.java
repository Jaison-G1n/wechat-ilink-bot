package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "skill-runtime")
public class SkillRuntimeProperties {

    private boolean enabled = true;

    private String botId = "wechat-ilink-bot";

    private Duration sessionTtl = Duration.ofHours(24);

    private Duration confirmationTtl = Duration.ofMinutes(10);

    private int maxUnrelatedTurns = 3;

    private int recentContextLimit = 4;

    private boolean intentModelEnabled = true;

    private int maxMemoryItems = 3;

    private int maxKnowledgeChunks = 5;

    private int maxKnowledgeCharacters = 4000;

    private int maxDraftSourceCharacters = 6000;

    /** 幂等记录残留回收阈值：IN_PROGRESS 超过该时长后允许重试接管。 */
    private Duration idempotencyReclaimTtl = Duration.ofMinutes(10);
}
