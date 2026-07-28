package com.example.ilinkbot.db.model;

import com.example.ilinkbot.db.enums.ReminderStatus;
import com.example.ilinkbot.db.enums.ReminderRecurrenceType;
import java.time.OffsetDateTime;

public record ReminderRecord(
        String id,
        long userId,
        String ilinkUserId,
        String title,
        String content,
        OffsetDateTime remindAt,
        ReminderRecurrenceType recurrenceType,
        String recurrenceTime,
        Integer recurrenceDayOfWeek,
        OffsetDateTime nextRunAt,
        ReminderStatus status,
        OffsetDateTime createdAt,
        OffsetDateTime sentAt,
        OffsetDateTime processingUntil
) {

    public ReminderRecord(String id, long userId, String ilinkUserId, String title, String content,
            OffsetDateTime remindAt, ReminderStatus status, OffsetDateTime createdAt,
            OffsetDateTime sentAt, OffsetDateTime processingUntil) {
        this(id, userId, ilinkUserId, title, content, remindAt,
                com.example.ilinkbot.db.enums.ReminderRecurrenceType.NONE, null, null, remindAt,
                status, createdAt, sentAt, processingUntil);
    }
}
