package com.example.ilinkbot.tools.health;

import com.example.ilinkbot.model.exercise.ActivityEnergyResult;
import com.example.ilinkbot.model.exercise.RecordActivityRequest;
import com.example.ilinkbot.service.exercise.ActivityRecordService;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.user.BotUserResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ActivityRecordTool {

    public static final String NAME = "record_activity";

    private final ActivityRecordService activityRecordService;
    private final UserHealthProfileService userHealthProfileService;
    private final BotUserResolver botUserResolver;

    @Tool(name = NAME, description = "仅在用户明确表示要记录已经完成的运动时使用。缺少真实体重时返回INSUFFICIENT_DATA，不使用默认体重。")
    public ActivityEnergyResult recordActivity(
            @ToolParam(description = "已完成运动的类型、时长、可选距离、强度和时间，不包含userId")
            RecordActivityRequest request,
            ToolContext toolContext
    ) {
        if (request == null) {
            return ActivityEnergyResult.failure("INVALID_REQUEST", "request is required");
        }
        try {
            long userId = botUserResolver.requireDatabaseUserId(toolContext);
            Double weightKg = userHealthProfileService.findByUserId(userId)
                    .map(record -> record.weightKg())
                    .orElse(null);
            if (weightKg == null || weightKg <= 0) {
                return ActivityEnergyResult.failure("INSUFFICIENT_DATA", "缺少用户体重，无法估算运动消耗");
            }
            ActivityEnergyResult result = activityRecordService.record(userId, request, weightKg);
            log.info("Tool completed name={} success={} errorCode={}", NAME, result.success(), result.errorCode());
            return result;
        } catch (BotUserResolver.UserContextRequiredException exception) {
            return ActivityEnergyResult.failure("USER_CONTEXT_REQUIRED", exception.getMessage());
        } catch (RuntimeException exception) {
            log.warn("ActivityRecordTool failed exceptionType={}", exception.getClass().getSimpleName());
            return ActivityEnergyResult.failure("ACTIVITY_RECORD_INTERNAL_ERROR", "activity recording failed");
        }
    }
}
