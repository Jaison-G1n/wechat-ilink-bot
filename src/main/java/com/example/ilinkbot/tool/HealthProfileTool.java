package com.example.ilinkbot.tool;

import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.model.exercise.UserHealthStatus;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import com.example.ilinkbot.service.chat.ToolExecutionRecorder;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
public class HealthProfileTool {

    public static final String NAME = "get_user_health_profile";
    public static final String UPDATE_NAME = "update_user_health_profile";
    private static final String USER_ID_CONTEXT_KEY = "userId";

    private final UserHealthProfileService userHealthProfileService;
    private final BotUserPersistenceService botUserPersistenceService;
    private final ToolExecutionRecorder recorder;

    @Tool(
        name = NAME,
        description = "获取当前用户健康档案，包括体重、身高、年龄、性别、活动水平和运动目标。" +
                      "在计算运动消耗或生成运动计划前，如果缺少用户身体信息时调用本工具。" +
                      "如果返回的字段为null，说明尚无该用户档案，需要引导用户提供信息。"
    )
    public UserHealthStatus getUserHealthProfile(ToolContext toolContext) {
        UserHealthStatus status = new UserHealthStatus();

        long startMs = System.currentTimeMillis();
        log.info("Tool start name={}");
        try {
            String userIdStr = resolveUserId(toolContext);
            if (userIdStr == null) {
                log.warn("HealthProfileTool: userId from ToolContext is null");
                return status;  // 空状态，LLM 会看到 null 字段
            }

            long numericUserId = botUserPersistenceService.findOrCreate(userIdStr).id();
            status.setUserId(numericUserId);
            recorder.recordStart(NAME);

            Optional<UserHealthProfileRecord> optRecord = userHealthProfileService.findByUserId(numericUserId);
            if (optRecord.isEmpty()) {
                log.info("HealthProfileTool: no health profile found for userId={}", numericUserId);
                return status;  // 空状态，LLM 会看到 null 字段
            }

            UserHealthProfileRecord record = optRecord.get();
            status.setSex(record.gender());
            status.setAgeYears(record.age());
            status.setHeightCm(record.heightCm());
            status.setWeightKg(record.weightKg());
            status.setActivityLevel(record.activityLevel());
            status.setGoal(record.goal());

            log.info("Tool result name={} success={}", NAME, true);
            log.info("HealthProfileTool: profile found for userId={} weightKg={} goal={}",
                    numericUserId, record.weightKg(), record.goal());

        } catch (RuntimeException exception) {
            log.warn("HealthProfileTool execution failed exceptionType={}",
                    exception.getClass().getSimpleName());
            log.debug("HealthProfileTool execution failure detail", exception);
        }

        long elapsedMs = System.currentTimeMillis() - startMs;
        log.info("Tool completed name={} elapsedMs={} success={}", NAME, elapsedMs, true);
        recorder.recordEnd(NAME, elapsedMs);
        return status;
    }


    @Tool(
        name = UPDATE_NAME,
        description = "更新用户健康档案信息。支持修改体重、身高、年龄、性别、活动水平和运动目标。"
    )
    public UserHealthStatus updateHealthProfile(
            @ToolParam(required = false, description = "新体重(kg)") Double weightKg,
            @ToolParam(required = false, description = "新身高(cm)") Double heightCm,
            @ToolParam(required = false, description = "新年龄") Integer age,
            @ToolParam(required = false, description = "性别 MALE/FEMALE") String gender,
            @ToolParam(required = false, description = "活动水平") String activityLevel,
            @ToolParam(required = false, description = "目标 FAT_LOSS/MAINTAIN/MUSCLE_GAIN") String goal,
            ToolContext toolContext
    ) {
        long startMs = System.currentTimeMillis();
        log.info("Tool start name={}", UPDATE_NAME);
        recorder.recordStart(UPDATE_NAME);
        try {
            String userIdStr = resolveUserId(toolContext);
            if (userIdStr == null) { return new UserHealthStatus(); }
            long numericUserId = botUserPersistenceService.findOrCreate(userIdStr).id();
            var existing = userHealthProfileService.findByUserId(numericUserId);
            double mergedWeight = weightKg != null ? weightKg : existing.map(r -> r.weightKg()).orElse(70.0);
            Double mergedHeight = heightCm != null ? heightCm : existing.map(r -> r.heightCm()).orElse(null);
            Integer mergedAge = age != null ? age : existing.map(r -> r.age()).orElse(null);
            String mergedGender = gender != null ? gender : existing.map(r -> r.gender()).orElse(null);
            String mergedActivity = normalizeActivityLevel(activityLevel != null ? activityLevel : existing.map(r -> r.activityLevel()).orElse(null));
            String mergedGoal = normalizeGoal(goal != null ? goal : existing.map(r -> r.goal()).orElse(null));
            userHealthProfileService.saveOrUpdate(numericUserId, mergedWeight, mergedHeight, mergedAge, mergedGender, mergedActivity, mergedGoal);
            UserHealthStatus result = new UserHealthStatus();
            result.setUserId(numericUserId);
            result.setSex(mergedGender);
            result.setAgeYears(mergedAge);
            result.setHeightCm(mergedHeight);
            result.setWeightKg(mergedWeight);
            result.setActivityLevel(mergedActivity);
            result.setGoal(mergedGoal);
            long elapsedMs = System.currentTimeMillis() - startMs;
            log.info("Tool completed name={} elapsedMs={} success={}", UPDATE_NAME, elapsedMs, true);
            recorder.recordEnd(UPDATE_NAME, elapsedMs);
            return result;
        } catch (RuntimeException e) {
            log.warn("updateHealthProfile failed", e);
            long elapsedMs = System.currentTimeMillis() - startMs;
            log.info("Tool completed name={} elapsedMs={} success={}", UPDATE_NAME, elapsedMs, false);
            recorder.recordEnd(UPDATE_NAME, elapsedMs);
            return new UserHealthStatus();
        }
    }


    private String normalizeActivityLevel(String value) {
        if (value == null || value.isBlank()) { return "MODERATELY_ACTIVE"; }
        if (!Set.of("SEDENTARY", "LIGHTLY_ACTIVE", "MODERATELY_ACTIVE", "VERY_ACTIVE", "EXTREMELY_ACTIVE").contains(value)) { return "MODERATELY_ACTIVE"; }
        return value;
    }

    private String normalizeGoal(String value) {
        if (value == null || value.isBlank()) { return "MAINTAIN"; }
        if (!Set.of("FAT_LOSS", "MAINTAIN", "MUSCLE_GAIN").contains(value)) { return "MAINTAIN"; }
        return value;
    }

    private String resolveUserId(ToolContext toolContext) {
        if (toolContext == null || toolContext.getContext() == null) {
            return null;
        }
        Object value = toolContext.getContext().get(USER_ID_CONTEXT_KEY);
        return value == null ? null : value.toString();
    }
}
