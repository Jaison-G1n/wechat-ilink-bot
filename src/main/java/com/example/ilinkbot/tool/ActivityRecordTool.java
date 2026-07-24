package com.example.ilinkbot.tool;

import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.model.exercise.ActivityEnergyResult;
import com.example.ilinkbot.model.exercise.RecordActivityRequest;
import com.example.ilinkbot.service.exercise.ActivityRecordService;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import com.example.ilinkbot.service.chat.ToolExecutionRecorder;

@Slf4j
@Component
@RequiredArgsConstructor
public class ActivityRecordTool {

    public static final String NAME = "record_activity";
    private static final String USER_ID_CONTEXT_KEY = "userId";

    private final ActivityRecordService activityRecordService;
    private final UserHealthProfileService userHealthProfileService;
    private final BotUserPersistenceService botUserPersistenceService;
    private final ToolExecutionRecorder recorder;

    @Tool(
        name = NAME,
        description = "记录用户已经完成的真实运动行为，自动计算实际消耗能量（千卡）。" +
                      "当用户表达以下内容时优先调用本工具：" +
                      "记录运动、完成跑步、跑步5km、跑了5公里、完成骑行、完成游泳、今天训练了多久。" +
                      "支持部分信息缺失（如只有运动类型和距离也可记录，时长默认为30分钟）。" +
                      "支持的运动类型：RUNNING（跑步）、WALKING（散步）、CYCLING（骑行）、" +
                      "SWIMMING（游泳）、STRENGTH（力量训练）。"
    )
    public ActivityEnergyResult recordActivity(
            @ToolParam(description = "用户的运动记录，包含运动类型、时长、可选距离和强度")
            RecordActivityRequest request,
            ToolContext toolContext
    ) {
        long numericUserId;
        long startMs = System.currentTimeMillis();
        log.info("Tool start name={}", NAME);
        recorder.recordStart(NAME);

        if (request == null) {
            ActivityEnergyResult r = ActivityEnergyResult.failure("INVALID_REQUEST", "request is required");
            log.info("Tool completed name={} elapsedMs={} success={}", NAME, 0, false);
            recorder.recordEnd(NAME, 0);
            return r;
        }

        try {
            String userIdStr = resolveUserId(toolContext);
            if (userIdStr == null) {
                return ActivityEnergyResult.failure("USER_NOT_FOUND", "user context is required");
            }
            numericUserId = botUserPersistenceService.findOrCreate(userIdStr).id();
            request.setUserId(numericUserId);
            recorder.recordStart(NAME);
            recorder.record(NAME);
        } catch (RuntimeException exception) {
            log.warn("ActivityRecordTool user resolution failed exceptionType={}", exception.getClass().getSimpleName());
            return ActivityEnergyResult.failure("USER_RESOLUTION_ERROR", "failed to resolve user identity");
        }

        double weightKg;
        try {
            weightKg = userHealthProfileService.getWeightKg(numericUserId);
        } catch (RuntimeException exception) {
            log.warn("ActivityRecordTool weight lookup failed, using default weightKg=70 exceptionType={}",
                    exception.getClass().getSimpleName());
            weightKg = 70.0;
        }

        ActivityEnergyResult result;
        try {
            result = activityRecordService.record(request, weightKg);
        } catch (RuntimeException exception) {
            log.warn("ActivityRecordTool execution failed exceptionType={}", exception.getClass().getSimpleName());
            log.debug("ActivityRecordTool execution failure detail", exception);
            result = ActivityEnergyResult.failure("ACTIVITY_RECORD_INTERNAL_ERROR", "activity recording failed");
        }
        long elapsedMs = System.currentTimeMillis() - startMs;
        log.info("Tool completed name={} elapsedMs={} success={}", NAME, elapsedMs, result.success());
        recorder.recordEnd(NAME, elapsedMs);
        return result;
    }

    private String resolveUserId(ToolContext toolContext) {
        if (toolContext == null || toolContext.getContext() == null) {
            return null;
        }
        Object value = toolContext.getContext().get(USER_ID_CONTEXT_KEY);
        return value == null ? null : value.toString();
    }
}
