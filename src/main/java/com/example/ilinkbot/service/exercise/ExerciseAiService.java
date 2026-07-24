package com.example.ilinkbot.service.exercise;

import com.example.ilinkbot.model.exercise.WorkoutPlanAiResult;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import java.util.List;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;

@Service
public class ExerciseAiService {
    private final ChatClient chatClient;

    public ExerciseAiService(ChatModel chatModel) {
        this.chatClient = ChatClient.builder(chatModel)
                .defaultSystem("你只生成结构化运动候选，不调用工具，也不计算最终热量；最终消耗由代码按固定MET重算。")
                .build();
    }

    public WorkoutPlanAiResult generatePlan(WorkoutPlanRequest request, String feedback) {
        return chatClient.prompt().user(buildPlanPrompt(request, feedback)).call().entity(WorkoutPlanAiResult.class);
    }

    private String buildPlanPrompt(WorkoutPlanRequest request, String feedback) {
        List<String> preferences = request.getExercisePreference() == null ? List.of() : request.getExercisePreference();
        List<String> equipment = request.getEquipment() == null ? List.of() : request.getEquipment();
        return """
                根据以下约束生成结构化运动候选：
                目标参考消耗：%s kcal
                体重：%s kg
                目标：%s
                可用时间：%s minutes
                运动偏好：%s
                器材：%s
                地点：%s
                最大强度：%s
                调整反馈：%s

                exerciseType只能是WALKING、RUNNING、CYCLING、SWIMMING、STRENGTH。
                intensity只能是LOW、MODERATE、HIGH。总时长不得超过可用时间，强度不得超过上限。
                不要依赖或编造estimatedCalories，系统会按固定MET重算。
                力量训练尽量提供sets和repetitions，不适用时为null。
                """.formatted(request.getTargetCalories(), request.getWeightKg(), request.getGoal(),
                request.getAvailableMinutes(), preferences, equipment, request.getLocation(),
                request.getMaxIntensity(), feedback == null ? "无" : feedback);
    }
}
