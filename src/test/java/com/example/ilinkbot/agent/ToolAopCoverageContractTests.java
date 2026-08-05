package com.example.ilinkbot.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.tools.DateTool;
import com.example.ilinkbot.tools.WeatherTool;
import com.example.ilinkbot.tools.blogger.MyNoteAnalyticsTool;
import com.example.ilinkbot.tools.blogger.NoteMetricsReportTool;
import com.example.ilinkbot.tools.blogger.SingleNotePublishingTool;
import com.example.ilinkbot.tools.blogger.WeeklyHealthPublishingTool;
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
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.annotation.Tool;

/** 覆盖契约：所有注册到 ChatClient 的 @Tool 方法都可被 Spring AOP（CGLIB）代理覆盖。 */
class ToolAopCoverageContractTests {

    private static final List<Class<?>> TOOL_CLASSES = List.of(
            WeatherTool.class, DateTool.class, ReminderTool.class, HealthProfileTool.class,
            EnergyInTool.class, PantryTool.class, RecipeTool.class, GroceryTool.class,
            NutritionTool.class, EnergyOutTool.class, WorkoutPlanTool.class,
            ActivityRecordTool.class, ExerciseSummaryTool.class, WeeklyHealthPublishingTool.class,
            SingleNotePublishingTool.class, MyNoteAnalyticsTool.class, NoteMetricsReportTool.class);

    @Test
    void everyRegisteredToolMethodIsAspectProxyable() {
        List<String> violations = new ArrayList<>();
        int methodCount = 0;
        for (Class<?> toolClass : TOOL_CLASSES) {
            assertThat(toolClass.getAnnotation(org.springframework.stereotype.Component.class))
                    .as("%s must be a Spring bean", toolClass.getSimpleName()).isNotNull();
            assertThat(Modifier.isFinal(toolClass.getModifiers()))
                    .as("%s must not be final for CGLIB proxy", toolClass.getSimpleName()).isFalse();
            for (Method method : toolClass.getDeclaredMethods()) {
                if (method.getAnnotation(Tool.class) == null) {
                    continue;
                }
                methodCount++;
                if (Modifier.isFinal(method.getModifiers())) {
                    violations.add(toolClass.getSimpleName() + "#" + method.getName() + " is final");
                }
                if (!Modifier.isPublic(method.getModifiers())) {
                    violations.add(toolClass.getSimpleName() + "#" + method.getName() + " is not public");
                }
            }
        }
        assertThat(methodCount).isGreaterThanOrEqualTo(20);
        assertThat(violations).isEmpty();
    }

    @Test
    void aspectPointcutMatchesToolAnnotationOnEveryRegisteredClass() throws Exception {
        // pointcut 基于 @Tool 注解，反射验证每个类的 @Tool 方法可被切面签名读取
        for (Class<?> toolClass : TOOL_CLASSES) {
            List<String> names = new ArrayList<>();
            for (Method method : toolClass.getDeclaredMethods()) {
                Tool tool = method.getAnnotation(Tool.class);
                if (tool != null) {
                    names.add(tool.name());
                }
            }
            assertThat(names).as("%s must expose @Tool methods", toolClass.getSimpleName()).isNotEmpty();
        }
    }
}
