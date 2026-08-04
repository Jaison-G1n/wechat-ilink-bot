package com.example.ilinkbot.config;

import com.example.ilinkbot.service.chat.AgentLoopGuard;
import com.example.ilinkbot.tools.DateTool;
import com.example.ilinkbot.tools.WeatherTool;
import com.example.ilinkbot.tools.health.ActivityRecordTool;
import com.example.ilinkbot.tools.health.EnergyInTool;
import com.example.ilinkbot.tools.health.EnergyOutTool;
import com.example.ilinkbot.tools.health.ExerciseSummaryTool;
import com.example.ilinkbot.tools.health.GroceryTool;
import com.example.ilinkbot.tools.health.HealthProfileTool;
import com.example.ilinkbot.tools.health.NutritionTool;
import com.example.ilinkbot.tools.health.PantryTool;
import com.example.ilinkbot.tools.health.RecipeTool;
import com.example.ilinkbot.tools.health.ReminderTool;
import com.example.ilinkbot.tools.health.WorkoutPlanTool;
import com.example.ilinkbot.tools.blogger.WeeklyHealthPublishingTool;
import com.example.ilinkbot.tools.blogger.SingleNotePublishingTool;
import com.example.ilinkbot.tools.blogger.MyNoteAnalyticsTool;
import com.example.ilinkbot.tools.blogger.NoteMetricsReportTool;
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
            WeeklyHealthPublishingTool weeklyHealthPublishingTool,
            SingleNotePublishingTool singleNotePublishingTool,
            MyNoteAnalyticsTool myNoteAnalyticsTool,
            NoteMetricsReportTool noteMetricsReportTool,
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
                        energyOutTool, workoutPlanTool, activityRecordTool, exerciseSummaryTool,
                        weeklyHealthPublishingTool, singleNotePublishingTool, myNoteAnalyticsTool,
                        noteMetricsReportTool)
                .build();
    }
}



