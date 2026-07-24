package com.example.ilinkbot.service.health;

import com.example.ilinkbot.model.health.HealthPlanningParseResult;
import com.example.ilinkbot.model.health.HealthPlanningResult;
import org.springframework.stereotype.Component;
import java.util.ArrayList;
import java.util.List;

@Component
public class HealthPlanningResponseFormatter {
    public String missing(HealthPlanningParseResult parsed) {
        List<String> questions = new ArrayList<>();
        if (parsed.missingFields().contains("peopleCount")) questions.add("这次一共几个人？");
        if (parsed.missingFields().contains("availableMinutes")) questions.add("今晚可用于运动多少分钟？");
        for (String field : parsed.missingFields()) {
            if (!"peopleCount".equals(field) && !"availableMinutes".equals(field)) {
                questions.add("还需要补充健康规划所需信息。");
                break;
            }
        }
        return questions.isEmpty() ? "还需要补充健康规划所需信息。" : String.join(" ", questions);
    }

    public String format(HealthPlanningResult result) {
        if (!result.success() && result.profile() == null) {
            return result.errorMessage() + (result.missingFields().isEmpty() ? "" : "；缺少：" + String.join("、", result.missingFields()));
        }
        StringBuilder reply = new StringBuilder("健康规划（热量和消耗均为参考估算）\n");
        if (result.mealPlan() != null && result.mealPlan().success()) {
            reply.append("晚餐：");
            reply.append(result.mealPlan().menu().stream().map(item -> item.getName())
                    .collect(java.util.stream.Collectors.joining("、")));
            if (result.nutrition() != null && result.nutrition().calculationComplete()) {
                reply.append("，约").append(result.nutrition().totalCalories()).append(" kcal");
            } else {
                reply.append("，营养数据不完整，未判定热量达标");
            }
            reply.append("\n");
        }
        if (result.workoutPlan() != null && result.workoutPlan().success()) {
            reply.append("运动：").append(result.workoutPlan().workouts().stream()
                    .map(item -> item.name() + " " + item.durationMinutes() + "分钟")
                    .collect(java.util.stream.Collectors.joining("、")))
                    .append("，预计消耗").append(result.workoutPlan().totalEstimatedCalories()).append(" kcal\n");
        } else if (result.workoutPlan() != null && "HEALTH_SAFETY_BLOCKED".equals(result.workoutPlan().errorCode())) {
            reply.append("运动：已因健康安全风险停止生成，请停止运动并及时寻求专业帮助。\n");
        }
        if (!result.adjustments().isEmpty()) reply.append("调整：").append(String.join("；", result.adjustments())).append("\n");
        if (!result.warnings().isEmpty()) reply.append("提示：").append(String.join("；",
                new java.util.LinkedHashSet<>(result.warnings())));
        return reply.toString().trim();
    }
}
