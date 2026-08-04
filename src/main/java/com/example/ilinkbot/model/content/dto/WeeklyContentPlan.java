package com.example.ilinkbot.model.content.dto;

import com.example.ilinkbot.knowledge.KnowledgeCitation;
import java.util.List;

/** 结构化周内容计划（模型输出，Java 校验后落库）。 */
public record WeeklyContentPlan(
        String weekStart,
        String weekEnd,
        String overallGoal,
        List<DayPlan> dailyPlans,
        List<String> contentThemes,
        List<String> safetyNotes
) {
    public WeeklyContentPlan {
        dailyPlans = dailyPlans == null ? List.of() : List.copyOf(dailyPlans);
        contentThemes = contentThemes == null ? List.of() : List.copyOf(contentThemes);
        safetyNotes = safetyNotes == null ? List.of() : List.copyOf(safetyNotes);
    }

    public record DayPlan(
            String date,
            String mealPlanSummary,
            String workoutPlanSummary,
            String contentTheme,
            String contentType,
            List<String> keyMaterials,
            String notes
    ) {
        public DayPlan {
            keyMaterials = keyMaterials == null ? List.of() : List.copyOf(keyMaterials);
        }
    }

    /** 含引用与状态的周计划聚合结果。 */
    public record WeeklyContentResult(
            long planId,
            String weekStart,
            String weekEnd,
            String overallGoal,
            List<DayPlan> dailyPlans,
            List<KnowledgeCitation> knowledgeCitations,
            String status
    ) {
        public WeeklyContentResult {
            dailyPlans = dailyPlans == null ? List.of() : List.copyOf(dailyPlans);
            knowledgeCitations = knowledgeCitations == null ? List.of() : List.copyOf(knowledgeCitations);
        }
    }
}
