package com.example.ilinkbot.service.exercise;

import com.example.ilinkbot.model.exercise.EnergyOutAiResult;
import com.example.ilinkbot.model.exercise.EnergyOutResult;
import com.example.ilinkbot.model.exercise.UserHealthStatus;
import com.example.ilinkbot.model.exercise.WorkoutPlanAiResult;
import com.example.ilinkbot.model.exercise.WorkoutPlanRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class ExerciseAiService {

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;

    public ExerciseAiService(
            ObjectMapper objectMapper,
            ChatClient.Builder builder){
        this.objectMapper = objectMapper;
        this.chatClient = builder.build();
    }

    public EnergyOutResult calculateEnergy(UserHealthStatus status) {
        String prompt = buildEnergyPrompt(status);
        String result = chatClient.prompt().user(prompt).call().content();
        result = cleanJson(result);
        try {
            EnergyOutAiResult aiResult = objectMapper.readValue(result, EnergyOutAiResult.class);
            if (aiResult.getPlannedExerciseCalories() == null) {
                throw new RuntimeException("AI returned null plannedExerciseCalories");
            }
            double planned = aiResult.getPlannedExerciseCalories();
            double minCal = aiResult.getMinCalories() != null ? aiResult.getMinCalories() : planned * 0.7;
            double maxCal = aiResult.getMaxCalories() != null ? aiResult.getMaxCalories() : planned * 1.3;
            String reason = aiResult.getCalculationReason() != null
                    ? aiResult.getCalculationReason()
                    : "基于用户身体数据计算";
            log.info("ExerciseAi calculateEnergy userId={} planned={}", status.getUserId(), planned);
            return EnergyOutResult.success(status.getUserId(), planned, minCal, maxCal, reason);
        } catch (RuntimeException | java.io.IOException e) {
            log.warn("ExerciseAi calculateEnergy JSON parse failed inputLength={}", result != null ? result.length() : 0);
            return EnergyOutResult.failure("AI_PROCESSING_ERROR", "运动消耗计算失败，请稍后重试");
        }
    }

    public WorkoutPlanAiResult generatePlan(WorkoutPlanRequest request) {
        String prompt = buildPlanPrompt(request);
        String result = chatClient.prompt().user(prompt).call().content();
        result = cleanJson(result);
        try {
            WorkoutPlanAiResult aiResult = objectMapper.readValue(result, WorkoutPlanAiResult.class);
            log.info("ExerciseAi generatePlan userId={} workouts={}",
                    request.getUserId(),
                    aiResult.getWorkouts() != null ? aiResult.getWorkouts().size() : 0);
            return aiResult;
        } catch (RuntimeException | java.io.IOException e) {
            log.warn("ExerciseAi generatePlan JSON parse failed inputLength={}", result != null ? result.length() : 0);
            return new WorkoutPlanAiResult();
        }
    }

    private String buildEnergyPrompt(UserHealthStatus status) {
        return """
                你是运动健康专家。根据用户信息计算每日应通过运动消耗的合理能量。

                用户信息：
                - 性别：%s
                - 年龄：%d岁
                - 身高：%scm
                - 体重：%skg
                - 活动水平：%s
                - 目标：%s

                只返回JSON（不要Markdown，不要解释）：
                {
                  "plannedExerciseCalories": 推荐每日运动消耗（整数，千卡）,
                  "minCalories": 合理范围下限（整数）,
                  "maxCalories": 合理范围上限（整数）,
                  "calculationReason": "简短中文说明"
                }

                要求：
                - 范围控制在80-800千卡
                减脂目标消耗要多于保持目标
                体重越大、活动越少，建议的运动消耗越高
                minCalories约为plannedExerciseCalories的70%%
                maxCalories约为plannedExerciseCalories的130%%
                """.formatted(
                status.getSex(),
                status.getAgeYears() != null ? status.getAgeYears() : 0,
                status.getHeightCm() != null ? String.valueOf(status.getHeightCm().intValue()) : "未知",
                status.getWeightKg() != null ? String.valueOf(status.getWeightKg().intValue()) : "未知",
                status.getActivityLevel(),
                status.getGoal()
        );
    }

    private String buildPlanPrompt(WorkoutPlanRequest request) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("你是运动规划专家。根据目标消耗热量生成运动方案。\n\n");
        prompt.append("目标信息：\n");
        prompt.append("- 目标消耗：").append(request.getTargetCalories().intValue()).append("千卡\n");
        prompt.append("- 用户体重：").append(request.getWeightKg().intValue()).append("kg\n");
        prompt.append("- 目标：").append(request.getGoal()).append("\n");

        List<String> preferences = request.getExercisePreference();
        if (preferences != null && !preferences.isEmpty()) {
            prompt.append("- 运动偏好：").append(String.join("、", preferences)).append("\n");
        }

        prompt.append("""

                只返回JSON（不要Markdown，不要解释）：
                {
                  "workouts": [
                    {
                      "exerciseType": "运动类型代码",
                      "exerciseName": "运动名称",
                      "durationMinutes": 整数,
                      "intensity": "MEDIUM",
                      "estimatedCalories": 整数,
                      "reason": "选择理由"
                    }
                  ],
                  "totalEstimatedCalories": 所有运动消耗总和
                }

                支持的运动类型：RUNNING（跑步）WALKING（散步）CYCLING（骑行）SWIMMING（游泳）STRENGTH（力量训练）
                要求：各运动消耗总和接近目标消耗(误差±10%%)；每项时长5-120分钟；至少包含2项运动
                """);

        return prompt.toString();
    }

    private String cleanJson(String result) {
        if (result == null) {
            throw new RuntimeException("AI returned null response");
        }
        result = result.trim();
        if (result.startsWith("```")) {
            result = result.replaceFirst("^```[a-zA-Z]*\\s*", "");
            result = result.replaceFirst("```$", "");
        }
        return result.trim();
    }
}
