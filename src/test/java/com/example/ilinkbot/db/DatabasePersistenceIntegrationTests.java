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
import com.example.ilinkbot.db.service.MediaMetadataPersistenceService;
import com.example.ilinkbot.db.enums.MediaType;
import com.example.ilinkbot.storage.StoredMedia;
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

    @Autowired
    private MediaMetadataPersistenceService mediaMetadataPersistenceService;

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
    void savesGeneratedAudioAndVideoMetadataWithoutBinaryContent() {
        String userId = uniqueUserId();
        ChatMessageRecord response = chatMessagePersistenceService.saveOutboundText(userId, "语音回答内容");
        StoredMedia audio = new StoredMedia("2026-07-22/generated-audio/audio.mp3", "audio/mpeg", "mp3", 12, "audio-sha", null, null);
        StoredMedia video = new StoredMedia("2026-07-22/video/video.mp4", "video/mp4", "mp4", 24, "video-sha", null, null);

        mediaMetadataPersistenceService.saveStoredMedia(response.id(), MediaType.GENERATED_AUDIO, audio, 5_000, null, null, "mp3", null);
        mediaMetadataPersistenceService.saveStoredMedia(response.id(), MediaType.VIDEO, video, 5_000, 720, 1280, "aac", null);

        var rows = jdbcTemplate.queryForList(
                "SELECT media_type, storage_path, size_bytes, duration_ms FROM media_metadata WHERE message_id = ? ORDER BY id",
                response.id()
        );
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).containsEntry("media_type", "AUDIO")
                .containsEntry("storage_path", audio.relativeStoragePath());
        assertThat(rows.get(1)).containsEntry("media_type", "VIDEO")
                .containsEntry("storage_path", video.relativeStoragePath());
        assertThat(rows.get(1)).doesNotContainKeys("bytes", "absolute_path");
    }

    @Test
    void recentTextConversationIsOrderedFilteredAndExcludesCurrentInbound() {
        String ilinkUserId = uniqueUserId();
        String previousMessageId = "message-" + UUID.randomUUID();
        String currentMessageId = "message-" + UUID.randomUUID();
        chatMessagePersistenceService.saveInboundIfAbsent(
                ilinkUserId,
                previousMessageId,
                UUID.randomUUID().toString(),
                com.example.ilinkbot.db.enums.ChatMessageType.TEXT,
                "南京邮电大学"
        );
        chatMessagePersistenceService.saveOutboundText(
                ilinkUserId,
                "怎么啦？提到南京邮电大学，是想查天气还是聊学校？"
        );
        chatMessagePersistenceService.saveFailedOutboundText(ilinkUserId, "这条发送失败", "network error");
        chatMessagePersistenceService.saveInboundIfAbsent(
                ilinkUserId,
                currentMessageId,
                UUID.randomUUID().toString(),
                com.example.ilinkbot.db.enums.ChatMessageType.TEXT,
                "那边天气咋样"
        );
        chatMessagePersistenceService.saveInboundText(uniqueUserId(), "其他用户消息");

        var history = chatMessagePersistenceService.findRecentTextConversation(
                ilinkUserId,
                currentMessageId,
                20
        );

        assertThat(history)
                .extracting(ChatMessageRecord::content)
                .containsExactly(
                        "南京邮电大学",
                        "怎么啦？提到南京邮电大学，是想查天气还是聊学校？"
                );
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
