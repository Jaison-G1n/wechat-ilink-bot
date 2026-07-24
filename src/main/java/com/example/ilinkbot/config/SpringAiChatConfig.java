package com.example.ilinkbot.config;

import com.example.ilinkbot.tool.PantryTool;
import com.example.ilinkbot.tool.DateTool;
import com.example.ilinkbot.tool.WeatherTool;
import com.example.ilinkbot.tool.NutritionTool;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SpringAiChatConfig {

    @Bean
    ChatClient agentChatClient(
            ChatClient.Builder builder,
            LargeLanguageModelProperties properties,
            WeatherTool weatherTool,
            PantryTool pantryTool,
            DateTool dateTool,
            NutritionTool nutritionTool
    ) {
        return builder
                .defaultSystem(properties.getSystemPrompt())
                .defaultTools(weatherTool, pantryTool, dateTool, nutritionTool)
                .build();
    }
}
