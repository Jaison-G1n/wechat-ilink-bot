package com.example.ilinkbot.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.tool.ActivityRecordTool;
import com.example.ilinkbot.tool.DateTool;
import com.example.ilinkbot.tool.EnergyInTool;
import com.example.ilinkbot.tool.EnergyOutTool;
import com.example.ilinkbot.tool.ExerciseSummaryTool;
import com.example.ilinkbot.tool.GroceryTool;
import com.example.ilinkbot.tool.HealthProfileTool;
import com.example.ilinkbot.tool.NutritionTool;
import com.example.ilinkbot.tool.PantryTool;
import com.example.ilinkbot.tool.RecipeTool;
import com.example.ilinkbot.tool.ReminderTool;
import com.example.ilinkbot.tool.WeatherTool;
import com.example.ilinkbot.tool.WorkoutPlanTool;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

class ToolRegistrationContractTests {
    private static final List<Class<?>> TOOLS = List.of(
            WeatherTool.class, DateTool.class, ReminderTool.class, HealthProfileTool.class,
            EnergyInTool.class, PantryTool.class, RecipeTool.class, GroceryTool.class,
            NutritionTool.class, EnergyOutTool.class, WorkoutPlanTool.class,
            ActivityRecordTool.class, ExerciseSummaryTool.class);

    @Test
    void centralAgentRegistersEveryExpectedToolExactlyOnce() {
        Method factory = java.util.Arrays.stream(SpringAiChatConfig.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("agentChatClient")).findFirst().orElseThrow();
        List<Class<?>> parameters = List.of(factory.getParameterTypes());
        assertThat(parameters).containsAll(TOOLS);
        assertThat(parameters.stream().filter(TOOLS::contains)).hasSize(TOOLS.size());
    }

    @Test
    void toolNamesAreUniqueAndDescriptionsArePresent() {
        Set<String> names = new HashSet<>();
        for (Class<?> toolClass : TOOLS) {
            assertThat(toolClass.isAnnotationPresent(Component.class)).isTrue();
            for (Method method : toolClass.getDeclaredMethods()) {
                Tool tool = method.getAnnotation(Tool.class);
                if (tool == null) continue;
                assertThat(tool.name()).isNotBlank();
                assertThat(tool.description()).isNotBlank();
                assertThat(names.add(tool.name())).as("duplicate @Tool name %s", tool.name()).isTrue();
            }
        }
        assertThat(names).hasSizeGreaterThanOrEqualTo(15);
    }

    @Test
    void toolInputContractsDoNotContainInternalUserIdFields() {
        List<String> violations = new ArrayList<>();
        for (Class<?> toolClass : TOOLS) {
            for (Method method : toolClass.getDeclaredMethods()) {
                if (method.getAnnotation(Tool.class) == null) continue;
                for (Class<?> parameterType : method.getParameterTypes()) {
                    if (parameterType == ToolContext.class || parameterType.getName().startsWith("java.")) continue;
                    collectUserIdFields(parameterType, method.getName(), violations, new HashSet<>());
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    private void collectUserIdFields(Class<?> type, String path, List<String> violations, Set<Class<?>> visited) {
        if (!visited.add(type) || type.isEnum() || type.isPrimitive()) return;
        for (var field : type.getDeclaredFields()) {
            if (field.isSynthetic()) continue;
            if (field.getName().equalsIgnoreCase("userId")) violations.add(path + "." + field.getName());
        }
        if (type.isRecord()) {
            for (RecordComponent component : type.getRecordComponents()) {
                if (component.getName().equalsIgnoreCase("userId")) violations.add(path + "." + component.getName());
            }
        }
    }
}

