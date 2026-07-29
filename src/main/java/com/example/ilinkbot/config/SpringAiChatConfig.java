package com.example.ilinkbot.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class SpringAiChatConfig {

    @Bean
    @Primary
    ChatClient plainChatClient(
            ChatClient.Builder builder,
            LargeLanguageModelProperties properties
    ) {
        return builder.clone()
                .defaultSystem(properties.getPlainSystemPrompt())
                .defaultOptions(OpenAiChatOptions.builder()
                        .model(properties.getPlainModel())
                        .temperature(properties.getTemperature()))
                .build();
    }

    @Bean
    ChatClient agentChatClient(
            ChatClient.Builder builder,
            LargeLanguageModelProperties properties
    ) {
        return builder.clone()
                .defaultSystem(properties.getPlainSystemPrompt())
                .defaultOptions(OpenAiChatOptions.builder()
                        .model(properties.getModel())
                        .temperature(properties.getTemperature()))
                .build();
    }
}



