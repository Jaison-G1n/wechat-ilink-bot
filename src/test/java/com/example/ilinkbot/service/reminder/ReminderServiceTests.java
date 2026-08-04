package com.example.ilinkbot.service.reminder;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.IlinkBotApplication;
import com.example.ilinkbot.db.enums.ReminderStatus;
import com.example.ilinkbot.db.enums.ReminderRecurrenceType;
import com.example.ilinkbot.db.model.ReminderRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(classes = IlinkBotApplication.class, properties = {
        "ilink.auto-start=false",
        "spring.ai.openai.api-key=test-key",
        "spring.ai.openai.chat.api-key=test-key",
        "vision.model.enabled=false",
        "image-generation.model.enabled=false",
        "tts.enabled=false",
        "reminder.enabled=false",
        "reminder.legacy-import-enabled=false",
        "xiaohongshu.mcp.process-enabled=false",
        "xiaohongshu.mcp.login-monitor-enabled=false"
})
class ReminderServiceTests {

    private static final Path DATABASE = createDatabasePath();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + DATABASE.toAbsolutePath());
    }

    @Autowired ReminderService reminderService;
    @Autowired JdbcTemplate jdbc;

    @Test
    void createsAndScopesRemindersByUser() {
        String userId = "reminder-user-a";
        String reminderId = reminderService.createReminder(
                userId,
                "喝水",
                OffsetDateTime.now(ZoneId.of("Asia/Shanghai")).plusMinutes(5),
                "喝一杯水");

        assertThat(reminderService.listActiveReminders(userId))
                .extracting(ReminderRecord::id)
                .containsExactly(reminderId);
        assertThat(reminderService.listActiveReminders("reminder-user-b")).isEmpty();
        assertThat(reminderService.cancelReminder("reminder-user-b", reminderId)).isFalse();
        assertThat(reminderService.cancelReminder(userId, reminderId)).isTrue();
        assertThat(reminderService.listActiveReminders(userId)).isEmpty();
    }

    @Test
    void claimsDueReminderOnceAndMarksItSent() {
        String userId = "reminder-user-c";
        String reminderId = reminderService.createReminder(
                userId,
                "测试到期",
                OffsetDateTime.now(ZoneId.of("Asia/Shanghai")).minusMinutes(1),
                "测试内容");
        OffsetDateTime now = OffsetDateTime.now(ZoneId.of("Asia/Shanghai"));

        List<ReminderRecord> claimed = reminderService.claimDueReminders(now, now.plusMinutes(5), 10);

        assertThat(claimed).extracting(ReminderRecord::id).contains(reminderId);
        assertThat(claimed).filteredOn(r -> r.id().equals(reminderId))
                .extracting(ReminderRecord::status).containsExactly(ReminderStatus.PROCESSING);
        assertThat(reminderService.markSent(reminderId, now)).isTrue();
        assertThat(reminderService.claimDueReminders(now.plusMinutes(1), now.plusMinutes(6), 10))
                .noneMatch(r -> r.id().equals(reminderId));
        assertThat(jdbc.queryForObject("SELECT status FROM reminder WHERE id=?", String.class, reminderId))
                .isEqualTo("SENT");
    }

    @Test
    void recurringReminderReturnsToPendingWithNextRunTime() {
        String userId = "reminder-recurring-user";
        OffsetDateTime firstRun = OffsetDateTime.now(ZoneId.of("Asia/Shanghai")).minusMinutes(1);
        String reminderId = reminderService.createReminder(
                userId, "每日喝水", firstRun, "喝一杯水", ReminderRecurrenceType.DAILY, "08:30", null);
        OffsetDateTime now = OffsetDateTime.now(ZoneId.of("Asia/Shanghai"));

        assertThat(reminderService.claimDueReminders(now, now.plusMinutes(5), 10))
                .extracting(ReminderRecord::id).contains(reminderId);
        OffsetDateTime nextRun = now.plusDays(1).withHour(8).withMinute(30).withSecond(0).withNano(0);
        assertThat(reminderService.markSent(reminderId, now, nextRun)).isTrue();

        ReminderRecord record = reminderService.listActiveReminders(userId).stream()
                .filter(item -> item.id().equals(reminderId)).findFirst().orElseThrow();
        assertThat(record.status()).isEqualTo(ReminderStatus.PENDING);
        assertThat(record.recurrenceType()).isEqualTo(ReminderRecurrenceType.DAILY);
        assertThat(record.nextRunAt()).isEqualTo(nextRun);
    }

    private static Path createDatabasePath() {
        try {
            return Files.createTempFile("reminder-service-", ".sqlite");
        } catch (java.io.IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
