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
            EnergyOutTool energyOutTool,
            WorkoutPlanTool workoutPlanTool,
            ActivityRecordTool activityRecordTool,
            HealthProfileTool healthProfileTool,
            ExerciseSummaryTool exerciseSummaryTool
    ) {
        return builder
                .defaultSystem(properties.getSystemPrompt())
                .defaultTools(weatherTool, pantryTool, dateTool, reminderTool,
                        energyOutTool, workoutPlanTool, activityRecordTool,
                        healthProfileTool,
                        exerciseSummaryTool)
                .build();
    }
}



