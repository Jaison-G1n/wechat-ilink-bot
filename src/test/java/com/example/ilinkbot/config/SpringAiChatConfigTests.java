package com.example.ilinkbot.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.tool.PantryTool;
import com.example.ilinkbot.tool.DateTool;
import com.example.ilinkbot.tool.WeatherTool;
import com.example.ilinkbot.tool.NutritionTool;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

class SpringAiChatConfigTests {

    @Test
    void registersSystemPromptWeatherPantryDateAndNutritionAsDefaultTools() {
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        ChatClient expected = mock(ChatClient.class);
        WeatherTool weatherTool = mock(WeatherTool.class);
        PantryTool pantryTool = mock(PantryTool.class);
        DateTool dateTool = mock(DateTool.class);
        NutritionTool nutritionTool = mock(NutritionTool.class);
        LargeLanguageModelProperties properties = new LargeLanguageModelProperties();
        properties.setSystemPrompt("system prompt");
        when(builder.defaultSystem("system prompt")).thenReturn(builder);
        when(builder.defaultTools(weatherTool, pantryTool, dateTool, nutritionTool)).thenReturn(builder);
        when(builder.build()).thenReturn(expected);

        ChatClient actual = new SpringAiChatConfig().agentChatClient(
                builder,
                properties,
                weatherTool,
                pantryTool,
                dateTool,
                nutritionTool
        );

        assertThat(actual).isSameAs(expected);
        verify(builder).defaultSystem("system prompt");
        verify(builder).defaultTools(weatherTool, pantryTool, dateTool, nutritionTool);
        verify(builder).build();
    }
}
