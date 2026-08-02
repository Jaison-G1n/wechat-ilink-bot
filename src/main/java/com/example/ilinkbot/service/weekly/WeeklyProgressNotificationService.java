package com.example.ilinkbot.service.weekly;

import com.example.ilinkbot.db.model.content.PendingWechatNotificationRecord;
import com.example.ilinkbot.db.repository.content.PendingWechatNotificationRepository;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Sends weekly progress without coupling notification delivery to the publishing job. */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeeklyProgressNotificationService {

    private static final int MAX_FLUSH_PER_MESSAGE = 3;
    private static final Duration RETRY_DELAY = Duration.ofMillis(500);

    private final BotUserResolver userResolver;
    private final PendingWechatNotificationRepository repository;
    private final WechatInteractionService wechatInteractionService;

    /** Sends a message that is not associated with a persisted weekly task. */
    public boolean sendBestEffort(String ilinkUserId, String message) {
        return StringUtils.hasText(ilinkUserId)
                && StringUtils.hasText(message)
                && wechatInteractionService.sendTextWithResult(ilinkUserId, message);
    }

    /** Sends immediately while the context works, otherwise stores the latest task state. */
    public boolean sendOrQueue(String ilinkUserId, long weeklyTaskId, String message) {
        if (!StringUtils.hasText(ilinkUserId) || !StringUtils.hasText(message)) return false;
        long userId = userResolver.requireDatabaseUserId(ilinkUserId);
        if (repository.existsForTask(weeklyTaskId)) {
            repository.upsert(userId, weeklyTaskId, message);
            log.info("流程=周计划 步骤=更新待补发通知 taskId={} userHash={}",
                    weeklyTaskId, mask(ilinkUserId));
            return false;
        }
        if (wechatInteractionService.sendTextWithResult(ilinkUserId, message)) return true;
        LockSupport.parkNanos(RETRY_DELAY.toNanos());
        if (wechatInteractionService.sendTextWithResult(ilinkUserId, message)) {
            log.info("流程=周计划 步骤=微信通知重试成功 taskId={} userHash={}",
                    weeklyTaskId, mask(ilinkUserId));
            return true;
        }
        repository.upsert(userId, weeklyTaskId, message);
        log.warn("流程=周计划 步骤=通知进入待补发队列 taskId={} userHash={}",
                weeklyTaskId, mask(ilinkUserId));
        return false;
    }

    /** Retries the newest task summaries after an inbound message refreshes the SDK context. */
    public void flushPending(String ilinkUserId) {
        if (!StringUtils.hasText(ilinkUserId)) return;
        long userId;
        try {
            userId = userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (RuntimeException exception) {
            log.warn("流程=周计划 步骤=读取待补发通知失败 userHash={} exceptionType={}",
                    mask(ilinkUserId), exception.getClass().getSimpleName());
            return;
        }
        List<PendingWechatNotificationRecord> pending =
                repository.findByUserId(userId, MAX_FLUSH_PER_MESSAGE);
        for (PendingWechatNotificationRecord notification : pending) {
            if (!wechatInteractionService.sendTextWithResult(ilinkUserId, notification.content())) {
                log.warn("流程=周计划 步骤=补发通知仍失败 taskId={} userHash={}",
                        notification.weeklyTaskId(), mask(ilinkUserId));
                return;
            }
            repository.delete(notification.id());
            log.info("流程=周计划 步骤=补发通知成功 taskId={} userHash={}",
                    notification.weeklyTaskId(), mask(ilinkUserId));
        }
    }

    private String mask(String value) {
        return value == null ? "unknown" : Integer.toHexString(value.hashCode());
    }
}
