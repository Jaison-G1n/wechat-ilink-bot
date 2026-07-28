package com.example.ilinkbot.service.reminder;

import com.example.ilinkbot.db.model.BotUserRecord;
import com.example.ilinkbot.db.enums.ReminderRecurrenceType;
import com.example.ilinkbot.db.model.ReminderRecord;
import com.example.ilinkbot.db.repository.ReminderRepository;
import com.example.ilinkbot.db.service.BotUserPersistenceService;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class ReminderService {

    private final ReminderRepository reminderRepository;
    private final BotUserPersistenceService botUserPersistenceService;

    @Transactional
    public String createReminder(String ilinkUserId, String title, OffsetDateTime remindAt, String content) {
        return createReminder(ilinkUserId, title, remindAt, content,
                ReminderRecurrenceType.NONE, null, null);
    }

    @Transactional
    public String createReminder(String ilinkUserId, String title, OffsetDateTime remindAt, String content,
            ReminderRecurrenceType recurrenceType, String recurrenceTime, Integer recurrenceDayOfWeek) {
        validateUser(ilinkUserId);
        if (!StringUtils.hasText(title)) {
            throw new IllegalArgumentException("title must not be blank");
        }
        if (remindAt == null) {
            throw new IllegalArgumentException("remindAt must not be null");
        }
        validateRecurrence(recurrenceType, recurrenceTime, recurrenceDayOfWeek);
        BotUserRecord user = botUserPersistenceService.findOrCreate(ilinkUserId);
        String id = UUID.randomUUID().toString();
        reminderRepository.insert(id, user.id(), title.trim(), content, remindAt,
                recurrenceType == null ? ReminderRecurrenceType.NONE : recurrenceType,
                recurrenceTime, recurrenceDayOfWeek);
        return id;
    }

    @Transactional(readOnly = true)
    public List<ReminderRecord> listActiveReminders(String ilinkUserId) {
        return findUser(ilinkUserId)
                .map(user -> reminderRepository.findActiveByUserId(user.id()))
                .orElseGet(List::of);
    }

    @Transactional
    public boolean cancelReminder(String ilinkUserId, String reminderId) {
        Optional<BotUserRecord> user = findUser(ilinkUserId);
        return user.isPresent() && StringUtils.hasText(reminderId)
                && reminderRepository.cancel(user.get().id(), reminderId.trim()) > 0;
    }

    @Transactional
    public List<ReminderRecord> claimDueReminders(
            OffsetDateTime now,
            OffsetDateTime processingUntil,
            int batchSize
    ) {
        reminderRepository.releaseExpiredProcessing(now);
        return reminderRepository.claimDue(now, processingUntil, batchSize);
    }

    @Transactional
    public boolean markSent(String reminderId, OffsetDateTime sentAt) {
        return reminderRepository.markSent(reminderId, sentAt, null);
    }

    @Transactional
    public boolean markSent(String reminderId, OffsetDateTime sentAt, OffsetDateTime nextRunAt) {
        return reminderRepository.markSent(reminderId, sentAt, nextRunAt);
    }

    @Transactional
    public boolean markFailed(String reminderId) {
        return reminderRepository.markFailed(reminderId);
    }

    @Transactional
    public boolean importLegacyReminder(
            String legacyId,
            String ilinkUserId,
            String title,
            String content,
            OffsetDateTime remindAt
    ) {
        if (!StringUtils.hasText(legacyId) || !StringUtils.hasText(ilinkUserId)
                || !StringUtils.hasText(title) || remindAt == null) {
            return false;
        }
        BotUserRecord user = botUserPersistenceService.findOrCreate(ilinkUserId);
        return reminderRepository.insertIfAbsent(legacyId, user.id(), title.trim(), content, remindAt,
                ReminderRecurrenceType.NONE, null, null);
    }

    @Transactional
    public int releaseProcessingForShutdown() {
        return reminderRepository.releaseProcessingForShutdown();
    }

    private void validateRecurrence(ReminderRecurrenceType recurrenceType, String recurrenceTime,
            Integer recurrenceDayOfWeek) {
        ReminderRecurrenceType type = recurrenceType == null ? ReminderRecurrenceType.NONE : recurrenceType;
        if (type == ReminderRecurrenceType.NONE) {
            return;
        }
        if (!StringUtils.hasText(recurrenceTime) || !recurrenceTime.matches("(?:[01]\\d|2[0-3]):[0-5]\\d")) {
            throw new IllegalArgumentException("recurrenceTime must use HH:mm");
        }
        if (type == ReminderRecurrenceType.WEEKLY
                && (recurrenceDayOfWeek == null || recurrenceDayOfWeek < 1 || recurrenceDayOfWeek > 7)) {
            throw new IllegalArgumentException("recurrenceDayOfWeek must be between 1 and 7");
        }
        if (type == ReminderRecurrenceType.DAILY && recurrenceDayOfWeek != null) {
            throw new IllegalArgumentException("daily reminder must not set recurrenceDayOfWeek");
        }
    }

    private Optional<BotUserRecord> findUser(String ilinkUserId) {
        if (!StringUtils.hasText(ilinkUserId)) {
            return Optional.empty();
        }
        return botUserPersistenceService.findByIlinkUserId(ilinkUserId.trim());
    }

    private void validateUser(String ilinkUserId) {
        if (!StringUtils.hasText(ilinkUserId)) {
            throw new IllegalArgumentException("ilinkUserId must not be blank");
        }
    }
}
