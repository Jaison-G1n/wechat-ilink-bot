package com.example.ilinkbot.context;

import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.skill.runtime.confirmation.ConfirmationRuntime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 生成稳定 conversationId：channel + botId + externalUserId，不在业务代码中硬编码 userId=conversationId。 */
@Component
@RequiredArgsConstructor
public class ConversationIdResolver {

    private final SkillRuntimeProperties properties;

    public String resolve(String channel, String externalUserId) {
        return ConfirmationRuntime.sha256(channel + ":" + properties.getBotId() + ":" + externalUserId);
    }

    public String botId() {
        return properties.getBotId();
    }
}
