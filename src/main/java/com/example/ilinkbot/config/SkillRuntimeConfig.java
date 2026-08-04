package com.example.ilinkbot.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SkillRuntimeConfig {

    /** 意图模型专用 ChatClient，仅做结构化路由输出，不注册任何业务 Tool。 */
    @Bean
    ChatClient intentChatClient(ChatClient.Builder builder, IntentModelProperties properties) {
        return builder.clone()
                .defaultOptions(OpenAiChatOptions.builder()
                        .model(properties.getModel())
                        .temperature(properties.getTemperature() == null ? 0.0 : properties.getTemperature())
                        )
                .build();
    }
}
