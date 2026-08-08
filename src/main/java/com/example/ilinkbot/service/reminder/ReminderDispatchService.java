package com.example.ilinkbot.service.reminder;

import com.example.ilinkbot.config.ReminderProperties;
import com.example.ilinkbot.db.enums.ReminderRecurrenceType;
import com.example.ilinkbot.db.model.ReminderRecord;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import java.time.OffsetDateTime;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.ZoneId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReminderDispatchService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");
    private final ReminderService reminderService;
    private final ReminderProperties properties;
    private final WechatInteractionService wechatInteractionService;

    public int dispatchDueReminders() {
        OffsetDateTime now = OffsetDateTime.now(ZONE);
        List<ReminderRecord> reminders;
        try {
            reminders = reminderService.claimDueReminders(
                    now,
                    now.plus(properties.getProcessingTimeout()),
                    properties.getBatchSize()
            );
        } catch (RuntimeException exception) {
            // SQLite 写锁竞争（消息事务或长事务正在写库）时跳过本轮，
            // 下一扫描周期会自动重试，避免把锁冲突升级成连接状态损坏。
            log.warn("Reminder claim skipped due to database contention exceptionType={}",
                    exception.getClass().getSimpleName());
            return 0;
        }
        for (ReminderRecord reminder : reminders) {
            dispatchOne(reminder);
        }
        return reminders.size();
    }

    public int releaseProcessingForShutdown() {
        return reminderService.releaseProcessingForShutdown();
    }

    public long shutdownTimeoutNanos() {
        return properties.getShutdownTimeout().toNanos();
    }

    private void dispatchOne(ReminderRecord reminder) {
        String content = "⏰【提醒到期】" + reminder.title()
                + "\n设定时间：" + reminder.remindAt()
                + "\n内容：" + (reminder.content() == null ? "" : reminder.content());
        try {
            if (wechatInteractionService.sendTextWithResult(reminder.ilinkUserId(), content)) {
                OffsetDateTime sentAt = OffsetDateTime.now(ZONE);
                OffsetDateTime nextRunAt = nextRunAt(reminder, sentAt);
                if (nextRunAt == null) {
                    reminderService.markSent(reminder.id(), sentAt);
                } else {
                    reminderService.markSent(reminder.id(), sentAt, nextRunAt);
                }
                log.info("Reminder sent reminderId={} userHash={}", reminder.id(), mask(reminder.ilinkUserId()));
            } else {
                reminderService.markFailed(reminder.id());
                log.warn("Reminder send rejected reminderId={} userHash={}",
                        reminder.id(), mask(reminder.ilinkUserId()));
            }
        } catch (RuntimeException exception) {
            reminderService.markFailed(reminder.id());
            log.error("Reminder dispatch failed reminderId={} exceptionType={}",
                    reminder.id(), exception.getClass().getSimpleName(), exception);
        }
    }

    private OffsetDateTime nextRunAt(ReminderRecord reminder, OffsetDateTime sentAt) {
        if (reminder.recurrenceType() == ReminderRecurrenceType.NONE) {
            return null;
        }
        LocalTime time = LocalTime.parse(reminder.recurrenceTime(), TIME_FORMAT);
        LocalDate date = sentAt.toInstant().atZone(ZONE).toLocalDate();
        if (reminder.recurrenceType() == ReminderRecurrenceType.DAILY) {
            return date.plusDays(1).atTime(time).atZone(ZONE).toOffsetDateTime();
        }
        DayOfWeek target = DayOfWeek.of(reminder.recurrenceDayOfWeek());
        LocalDate nextDate = date.plusDays(1);
        while (nextDate.getDayOfWeek() != target) {
            nextDate = nextDate.plusDays(1);
        }
        return nextDate.atTime(time).atZone(ZONE).toOffsetDateTime();
    }

    private String mask(String userId) {
        return userId == null ? "unknown" : Integer.toHexString(userId.hashCode());
    }
}
