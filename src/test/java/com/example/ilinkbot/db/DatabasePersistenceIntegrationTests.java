package com.example.ilinkbot.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.db.enums.ImageGenerationStatus;
import com.example.ilinkbot.db.enums.ModelCallStatus;
import com.example.ilinkbot.db.enums.ModelCapability;
import com.example.ilinkbot.db.enums.ModelProvider;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.db.model.GenerationContextRecord;
import com.example.ilinkbot.db.model.ImageGenerationTaskRecord;
import com.example.ilinkbot.db.model.ModelCallLogRecord;
import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.example.ilinkbot.db.service.GenerationContextService;
import com.example.ilinkbot.db.service.ImageGenerationTaskPersistenceService;
import com.example.ilinkbot.db.service.ModelCallLogPersistenceService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class DatabasePersistenceIntegrationTests extends SqliteIntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private BotUserPersistenceService botUserPersistenceService;

    @Autowired
    private ChatMessagePersistenceService chatMessagePersistenceService;

    @Autowired
    private ModelCallLogPersistenceService modelCallLogPersistenceService;

    @Autowired
    private ImageGenerationTaskPersistenceService imageGenerationTaskPersistenceService;

    @Autowired
    private GenerationContextService generationContextService;

    @Test
    void flywayCreatesBusinessTables() {
        Integer tableCount = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM sqlite_master
                        WHERE type = 'table'
                          AND name IN (
                              'bot_user',
                              'chat_message',
                              'media_metadata',
                              'model_call_log',
                              'image_generation_task',
                              'generation_context',
                              'audio_task_context'
                          )
                        """,
                Integer.class
        );

        Integer migrationCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = 1",
                Integer.class
        );

        assertThat(tableCount).isEqualTo(7);
        assertThat(migrationCount).isEqualTo(1);
    }

    @Test
    void createAndQueryUserByIlinkUserId() {
        String ilinkUserId = uniqueUserId();

        var created = botUserPersistenceService.findOrCreate(ilinkUserId);
        var queried = botUserPersistenceService.findByIlinkUserId(ilinkUserId);

        assertThat(created.id()).isPositive();
        assertThat(queried).isPresent();
        assertThat(queried.get().ilinkUserId()).isEqualTo(ilinkUserId);
    }

    @Test
    void saveInboundTextMessage() {
        String ilinkUserId = uniqueUserId();

        ChatMessageRecord message = chatMessagePersistenceService.saveInboundText(ilinkUserId, "hello db");

        assertThat(message.id()).isPositive();
        assertThat(message.content()).isEqualTo("hello db");
        assertThat(message.direction().name()).isEqualTo("INBOUND");
        assertThat(message.messageType().name()).isEqualTo("TEXT");
        assertThat(message.status().name()).isEqualTo("RECEIVED");
    }

    @Test
    void saveSuccessfulModelCallLog() {
        String ilinkUserId = uniqueUserId();
        ChatMessageRecord message = chatMessagePersistenceService.saveInboundText(ilinkUserId, "hello ai");

        ModelCallLogRecord started = modelCallLogPersistenceService.start(
                message.userId(),
                message.id(),
                ModelProvider.QWEN,
                ModelCapability.CHAT,
                "qwen3.7-plus"
        );
        ModelCallLogRecord succeeded = modelCallLogPersistenceService.markSucceeded(
                started.id(),
                "request-1",
                123,
                null,
                null
        );

        assertThat(succeeded.status()).isEqualTo(ModelCallStatus.SUCCEEDED);
        assertThat(succeeded.requestId()).isEqualTo("request-1");
        assertThat(succeeded.latencyMs()).isEqualTo(123);
        assertThat(succeeded.finishedAt()).isNotNull();
    }

    @Test
    void createAndUpdateImageGenerationTaskStatus() {
        String ilinkUserId = uniqueUserId();

        ImageGenerationTaskRecord created = imageGenerationTaskPersistenceService.createImageGenerationPending(
                ilinkUserId,
                null,
                "wanx-v1",
                "a corgi on the beach",
                "low quality",
                "1024*1024"
        );
        String providerTaskId = "task-" + UUID.randomUUID();
        ImageGenerationTaskRecord submitted = imageGenerationTaskPersistenceService.markSubmitted(
                created.id(),
                providerTaskId
        );
        ImageGenerationTaskRecord succeeded = imageGenerationTaskPersistenceService.updateStatus(
                submitted.id(),
                ImageGenerationStatus.SUCCEEDED,
                "https://example.com/generated.png",
                null,
                null
        );

        assertThat(created.status()).isEqualTo(ImageGenerationStatus.PENDING);
        assertThat(submitted.providerTaskId()).isEqualTo(providerTaskId);
        assertThat(succeeded.status()).isEqualTo(ImageGenerationStatus.SUCCEEDED);
        assertThat(succeeded.imageUrl()).isEqualTo("https://example.com/generated.png");
        assertThat(succeeded.completedAt()).isNotNull();
    }

    @Test
    void saveAndUpdateLatestGenerationPrompt() {
        String ilinkUserId = uniqueUserId();

        GenerationContextRecord first = generationContextService.updateLatestPrompt(
                ilinkUserId,
                "first prompt",
                "1024*1024",
                "https://example.com/first.png",
                null
        );
        GenerationContextRecord updated = generationContextService.updateLatestPrompt(
                ilinkUserId,
                "make it 16:9",
                "1280*720",
                "https://example.com/updated.png",
                null
        );

        assertThat(updated.id()).isEqualTo(first.id());
        assertThat(updated.latestPrompt()).isEqualTo("make it 16:9");
        assertThat(updated.latestSize()).isEqualTo("1280*720");
        assertThat(generationContextService.findByIlinkUserId(ilinkUserId)).isPresent();
    }

    private String uniqueUserId() {
        return UUID.randomUUID() + "@im.wechat";
    }
}
