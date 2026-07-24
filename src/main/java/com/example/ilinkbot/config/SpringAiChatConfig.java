package com.example.ilinkbot.config;

import com.example.ilinkbot.tool.PantryTool;
import com.example.ilinkbot.tool.DateTool;
import com.example.ilinkbot.tool.EnergyInTool;
import com.example.ilinkbot.tool.NutritionTool;
import com.example.ilinkbot.tool.ReminderTool;
import com.example.ilinkbot.tool.RecipeTool;
import com.example.ilinkbot.tool.GroceryTool;
import com.example.ilinkbot.tool.WeatherTool;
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
            ReminderTool reminderTool,
            NutritionTool nutritionTool,
            EnergyInTool energyInTool,
            RecipeTool recipeTool,
            GroceryTool groceryTool
    ) {
        return builder
                .defaultSystem(properties.getSystemPrompt())
                .defaultTools(weatherTool, pantryTool, dateTool, reminderTool, nutritionTool, energyInTool, recipeTool, groceryTool)
                .build();
    }
}
