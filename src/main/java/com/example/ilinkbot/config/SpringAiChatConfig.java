package com.example.ilinkbot.config;

import com.example.ilinkbot.tool.ActivityRecordTool;
import com.example.ilinkbot.tool.DateTool;
import com.example.ilinkbot.tool.EnergyOutTool;
import com.example.ilinkbot.tool.HealthProfileTool;
import com.example.ilinkbot.tool.PantryTool;
import com.example.ilinkbot.tool.ReminderTool;
import com.example.ilinkbot.tool.WeatherTool;
import com.example.ilinkbot.tool.WorkoutPlanTool;
import com.example.ilinkbot.tool.ExerciseSummaryTool;
import com.example.ilinkbot.tool.EnergyInTool;
import com.example.ilinkbot.tool.GroceryTool;
import com.example.ilinkbot.tool.NutritionTool;
import com.example.ilinkbot.tool.RecipeTool;
import com.example.ilinkbot.service.chat.AgentLoopGuard;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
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
            LargeLanguageModelProperties properties,
            WeatherTool weatherTool,
            PantryTool pantryTool,
            DateTool dateTool,
            ReminderTool reminderTool,
            EnergyInTool energyInTool,
            RecipeTool recipeTool,
            GroceryTool groceryTool,
            NutritionTool nutritionTool,
            EnergyOutTool energyOutTool,
            WorkoutPlanTool workoutPlanTool,
            ActivityRecordTool activityRecordTool,
            HealthProfileTool healthProfileTool,
            ExerciseSummaryTool exerciseSummaryTool,
            AgentLoopGuard agentLoopGuard
    ) {
        return builder.clone()
                .defaultSystem(properties.getSystemPrompt())
                .defaultOptions(OpenAiChatOptions.builder()
                        .model(properties.getModel())
                        .temperature(properties.getTemperature()))
                .defaultAdvisors(ToolCallingAdvisor.builder()
                        .toolExecutionEligibilityChecker(agentLoopGuard)
                        .build())
                .defaultTools(weatherTool, dateTool, reminderTool, healthProfileTool,
                        energyInTool, pantryTool, recipeTool, groceryTool, nutritionTool,
                        energyOutTool, workoutPlanTool, activityRecordTool, exerciseSummaryTool)
                .build();
    }
}



