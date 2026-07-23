package com.example.ilinkbot.config;

import com.example.ilinkbot.tool.GroceryTool;
import com.example.ilinkbot.tool.DateTool;
import com.example.ilinkbot.tool.WeatherTools;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 配置普通聊天使用的 Spring AI 客户端及可调用工具。 */
@Configuration
public class SpringAiChatConfig {

    /** 注册天气工具；模型会根据工具描述自行决定是否调用。 */
    @Bean
    public ChatClient chatClient(
            ChatModel chatModel,
            LargeLanguageModelProperties properties,
            WeatherTools weatherTools,
            GroceryTool groceryTool,
            DateTool dateTool
    ) {
        return ChatClient.builder(chatModel)
                .defaultSystem(properties.getSystemPrompt())
                .defaultTools(weatherTools, groceryTool, dateTool)
                .build();
    }
}
