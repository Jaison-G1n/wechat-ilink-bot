package com.example.ilinkbot.tools.health;

import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.model.exercise.UserHealthProfileResult;
import com.example.ilinkbot.model.exercise.UserHealthStatus;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class HealthProfileTool {

    public static final String NAME = "get_user_health_profile";
    public static final String UPDATE_NAME = "update_user_health_profile";

    private final UserHealthProfileService profileService;
    private final BotUserResolver botUserResolver;

    @Tool(name = NAME, description = "获取当前用户健康档案。返回结构化缺失字段，不返回内部userId。")
    public UserHealthProfileResult getUserHealthProfile(ToolContext context) {
        try {
            long userId = botUserResolver.requireDatabaseUserId(context);
            return profileService.findByUserId(userId)
                    .map(this::toResult)
                    .orElseGet(() -> UserHealthProfileResult.failure(
                            "PROFILE_NOT_FOUND", "尚未建立健康档案"));
        } catch (BotUserResolver.UserContextRequiredException exception) {
            return UserHealthProfileResult.failure("USER_CONTEXT_REQUIRED", exception.getMessage());
        } catch (RuntimeException exception) {
            log.warn("HealthProfileTool query failed exceptionType={}", exception.getClass().getSimpleName());
            return UserHealthProfileResult.failure("HEALTH_PROFILE_INTERNAL_ERROR", "健康档案查询失败");
        }
    }

    @Tool(name = UPDATE_NAME, description = "更新当前用户明确提供的健康档案字段。不会为缺失字段生成默认值。")
    public UserHealthProfileResult updateHealthProfile(
            @ToolParam(required = false, description = "体重kg") Double weightKg,
            @ToolParam(required = false, description = "身高cm") Double heightCm,
            @ToolParam(required = false, description = "年龄") Integer age,
            @ToolParam(required = false, description = "MALE或FEMALE") String gender,
            @ToolParam(required = false, description = "活动水平") String activityLevel,
            @ToolParam(required = false, description = "FAT_LOSS、MAINTENANCE或MUSCLE_GAIN") String goal,
            @ToolParam(required = false, description = "饮食限制") String dietaryRestrictions,
            ToolContext context
    ) {
        try {
            long userId = botUserResolver.requireDatabaseUserId(context);
            UserHealthProfileRecord existing = profileService.findByUserId(userId).orElse(null);
            String normalizedGoal = normalizeGoal(goal);
            UserHealthProfileRecord saved = profileService.saveOrUpdate(
                    userId,
                    supplied(weightKg, existing == null ? null : existing.weightKg()),
                    supplied(heightCm, existing == null ? null : existing.heightCm()),
                    supplied(age, existing == null ? null : existing.age()),
                    supplied(normalize(gender), existing == null ? null : existing.gender()),
                    supplied(normalizeActivity(activityLevel), existing == null ? null : existing.activityLevel()),
                    supplied(normalizedGoal, existing == null ? null : existing.goal()),
                    supplied(dietaryRestrictions, existing == null ? null : existing.dietaryRestrictions())
            );
            return toResult(saved);
        } catch (BotUserResolver.UserContextRequiredException exception) {
            return UserHealthProfileResult.failure("USER_CONTEXT_REQUIRED", exception.getMessage());
        } catch (IllegalArgumentException exception) {
            return UserHealthProfileResult.failure(exception.getMessage(), "健康档案字段无效");
        } catch (RuntimeException exception) {
            log.warn("HealthProfileTool update failed exceptionType={}", exception.getClass().getSimpleName());
            return UserHealthProfileResult.failure("HEALTH_PROFILE_INTERNAL_ERROR", "健康档案更新失败");
        }
    }

    private UserHealthProfileResult toResult(UserHealthProfileRecord record) {
        UserHealthStatus status = new UserHealthStatus();
        status.setSex(record.gender());
        status.setAgeYears(record.age());
        status.setHeightCm(record.heightCm());
        status.setWeightKg(record.weightKg());
        status.setActivityLevel(mapActivity(record.activityLevel()));
        status.setGoal(mapGoal(record.goal()));
        status.setDietaryRestrictions(record.dietaryRestrictions());
        List<String> warnings = new ArrayList<>();
        if ("WEIGHT_GAIN".equals(record.goal())) {
            warnings.add("旧目标WEIGHT_GAIN仅按MUSCLE_GAIN兼容读取；主动更新后才会保存新枚举。");
        }
        return UserHealthProfileResult.success(status, warnings);
    }

    private String mapGoal(String goal) {
        if ("MAINTAIN".equals(goal)) return "MAINTENANCE";
        if ("WEIGHT_GAIN".equals(goal)) return "MUSCLE_GAIN";
        return goal;
    }

    private String mapActivity(String level) {
        return "EXTREMELY_ACTIVE".equals(level) ? "EXTRA_ACTIVE" : level;
    }

    private String normalizeGoal(String goal) {
        String value = normalize(goal);
        if ("MAINTAIN".equals(value)) return "MAINTENANCE";
        if ("WEIGHT_GAIN".equals(value)) return "MUSCLE_GAIN";
        return value;
    }

    private String normalizeActivity(String activity) {
        String value = normalize(activity);
        if ("EXTREMELY_ACTIVE".equals(value)) return "EXTRA_ACTIVE";
        return value;
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private <T> T supplied(T value, T existing) {
        return value != null ? value : existing;
    }
}
