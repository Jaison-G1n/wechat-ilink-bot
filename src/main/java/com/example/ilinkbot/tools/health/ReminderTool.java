package com.example.ilinkbot.tools.health;

import com.example.ilinkbot.db.enums.ReminderRecurrenceType;
import com.example.ilinkbot.model.date.DateResult;
import com.example.ilinkbot.model.reminder.ReminderListResp;
import com.example.ilinkbot.model.reminder.ReminderRequest;
import com.example.ilinkbot.model.reminder.ReminderResp;
import com.example.ilinkbot.service.reminder.ReminderService;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ReminderTool {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter TIME_FORMAT_SINGLE_DIGIT_HOUR = DateTimeFormatter.ofPattern("H:mm");

    private final ReminderService reminderService;

    @Tool(name = "create_reminder", description = "Create a one-time or recurring reminder. "
            + "The caller must get user confirmation before executing this write operation. "
            + "For one-time reminders remindAt must be a full ISO datetime (2026-08-03T16:15:00+08:00), "
            + "HH:mm (16:15, today), or relative (10分钟后, 2小时后). "
            + "Never pass a date-only value like 2026-08-03, it cannot be parsed. "
            + "For daily reminders set recurrence=DAILY and repeatTime=HH:mm. "
            + "For weekly reminders set recurrence=WEEKLY, repeatTime=HH:mm and repeatWeekday=1..7.")
    public ReminderResp createReminder(ReminderRequest request, ToolContext context) {
        String userId = userId(context);
        if (request == null || blank(request.getTitle())) {
            return ReminderResp.fail("title must not be blank");
        }
        ReminderRecurrenceType recurrence;
        try {
            recurrence = parseRecurrence(request.getRecurrence());
            OffsetDateTime remindAt = resolveReminderAt(request, recurrence);
            String id = recurrence == ReminderRecurrenceType.NONE
                    ? reminderService.createReminder(userId, request.getTitle(), remindAt, request.getContent())
                    : reminderService.createReminder(userId, request.getTitle(), remindAt,
                    request.getContent(), recurrence, normalizedTime(request.getRepeatTime()),
                    request.getRepeatWeekday());
            return ReminderResp.ok(id);
        } catch (IllegalArgumentException exception) {
            return ReminderResp.fail(exception.getMessage());
        }
    }

    @Tool(name = "cancel_reminder", description = "Cancel a reminder owned by the current user. Pass reminderId.")
    public ReminderResp cancelReminder(String reminderId, ToolContext context) {
        String userId = userId(context);
        if (blank(reminderId)) {
            return ReminderResp.fail("reminderId must not be blank");
        }
        return reminderService.cancelReminder(userId, reminderId)
                ? ReminderResp.ok(reminderId)
                : ReminderResp.fail("reminder not found or already completed");
    }

    @Tool(name = "list_reminders", description = "List active reminders owned by the current user.")
    public ReminderListResp listReminders(ToolContext context) {
        String userId = userId(context);
        var items = reminderService.listActiveReminders(userId).stream()
                .map(ReminderListResp.ReminderItem::fromRecord)
                .toList();
        return ReminderListResp.ok(items);
    }

    private OffsetDateTime resolveReminderAt(ReminderRequest request, ReminderRecurrenceType recurrence) {
        if (recurrence != ReminderRecurrenceType.NONE) {
            LocalTime time = parseTime(request.getRepeatTime());
            OffsetDateTime now = OffsetDateTime.now(ZONE);
            LocalDate date = now.toLocalDate();
            if (recurrence == ReminderRecurrenceType.DAILY) {
                OffsetDateTime candidate = date.atTime(time).atZone(ZONE).toOffsetDateTime();
                return candidate.isAfter(now) ? candidate : date.plusDays(1).atTime(time)
                        .atZone(ZONE).toOffsetDateTime();
            }
            Integer weekday = request.getRepeatWeekday();
            if (weekday == null || weekday < 1 || weekday > 7) {
                throw new IllegalArgumentException("repeatWeekday must be between 1 and 7");
            }
            DayOfWeek target = DayOfWeek.of(weekday);
            OffsetDateTime candidate = date.atTime(time).atZone(ZONE).toOffsetDateTime();
            int days = (target.getValue() - date.getDayOfWeek().getValue() + 7) % 7;
            if (days == 0 && !candidate.isAfter(now)) {
                days = 7;
            }
            return date.plusDays(days).atTime(time).atZone(ZONE).toOffsetDateTime();
        }
        if (blank(request.getRemindAt())) {
            throw new IllegalArgumentException("remindAt must not be blank");
        }
        String normalized = request.getRemindAt().trim().replaceAll("\\s+", "");
        if (normalized.matches("\\d+分钟后")) {
            return OffsetDateTime.now(ZONE).plusMinutes(Long.parseLong(normalized.replace("分钟后", "")));
        }
        if (normalized.matches("\\d+小时后")) {
            return OffsetDateTime.now(ZONE).plusHours(Long.parseLong(normalized.replace("小时后", "")));
        }
        try {
            return OffsetDateTime.parse(normalized);
        } catch (DateTimeParseException ignored) {
            // 不是完整 ISO 时间，继续尝试 HH:mm
        }
        try {
            LocalTime time = parseClockTime(normalized);
            OffsetDateTime now = OffsetDateTime.now(ZONE);
            OffsetDateTime candidate = now.toLocalDate().atTime(time).atZone(ZONE).toOffsetDateTime();
            if (!candidate.isAfter(now)) {
                throw new IllegalArgumentException("提醒时间 " + normalized + " 已过，请确认改为明天或使用\"X分钟后\"");
            }
            return candidate;
        } catch (DateTimeParseException ignored) {
            // 既不是 HH:mm 也不是完整 ISO，明确报错，绝不静默兜底为当天零点
        }
        throw new IllegalArgumentException("无法解析提醒时间：" + request.getRemindAt()
                + "，请使用完整时间（如 16:15 或 2026-08-03T16:15:00+08:00）或相对时间（如 10分钟后）");
    }

    private LocalTime parseClockTime(String normalized) {
        try {
            return LocalTime.parse(normalized, TIME_FORMAT);
        } catch (DateTimeParseException ignored) {
            return LocalTime.parse(normalized, TIME_FORMAT_SINGLE_DIGIT_HOUR);
        }
    }

    private ReminderRecurrenceType parseRecurrence(String value) {
        if (blank(value)) {
            return ReminderRecurrenceType.NONE;
        }
        try {
            return ReminderRecurrenceType.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("recurrence must be NONE, DAILY, or WEEKLY");
        }
    }

    private LocalTime parseTime(String value) {
        if (blank(value)) {
            throw new IllegalArgumentException("repeatTime must use HH:mm");
        }
        try {
            return LocalTime.parse(value.trim(), TIME_FORMAT);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("repeatTime must use HH:mm");
        }
    }

    private String normalizedTime(String value) {
        return blank(value) ? null : value.trim();
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private String userId(ToolContext context) {
        Object value = context == null || context.getContext() == null
                ? null : context.getContext().get("userId");
        if (value == null || value.toString().isBlank()) {
            throw new IllegalArgumentException("userId context is required");
        }
        return value.toString();
    }
}
