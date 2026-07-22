package com.example.ilinkbot.config;


import com.example.ilinkbot.tool.CityCodeTool;
import com.example.ilinkbot.tool.RecipeTool;
import com.example.ilinkbot.tool.RequirementTool;
import com.example.ilinkbot.tool.WeatherTool;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;



@Configuration
public class AiConfig {


    @Bean
    public ChatClient chatClient(
            ChatClient.Builder builder,
            WeatherTool weatherTool,
            CityCodeTool cityCodeTool,
            RecipeTool recipeTool,
            RequirementTool requirementTool
    ){


        return builder
                .defaultOptions(
                        OpenAiChatOptions.builder()
                                .model("qwen3.7-plus")
                                .temperature(0.7)
                                .build()
                )
                .defaultTools(
                        weatherTool,
                        cityCodeTool,
                        recipeTool,
                        requirementTool
                )
                .build();

    }



    @Bean
    public ChatClient voiceChatClient(
            ChatClient.Builder builder
    ){

        return builder
                .defaultOptions(

                        OpenAiChatOptions.builder()
                                .model(
                                        "qwen3.5-flash-2026-02-23"
                                )
                                .temperature(0.7)
                                .build()

                )
                .build();

    }


}