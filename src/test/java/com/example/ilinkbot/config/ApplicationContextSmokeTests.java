package com.example.ilinkbot.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.IlinkBotApplication;
import com.example.ilinkbot.controller.workflow.BloggerWorkflowController;
import com.example.ilinkbot.service.health.HealthPlanningService;
import com.example.ilinkbot.tools.health.PantryTool;
import com.example.ilinkbot.tools.health.RecipeTool;
import com.example.ilinkbot.tools.health.WorkoutPlanTool;
import com.example.ilinkbot.tools.WeatherTool;
import com.example.ilinkbot.handler.ImageMessageHandler;
import com.example.ilinkbot.service.recipe.RecipeChatService;
import com.example.ilinkbot.service.video.SubtitleVideoService;
import com.example.ilinkbot.service.voice.VoiceReplyService;
import com.example.ilinkbot.service.reminder.ReminderDispatchService;
import com.example.ilinkbot.service.blogger.XiaohongshuMcpPublishService;
import com.example.ilinkbot.service.chat.AgentLoopGuard;
import com.example.ilinkbot.scheduler.ReminderPushScheduler;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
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
        "xiaohongshu.mcp.process-enabled=false",
        "xiaohongshu.mcp.login-monitor-enabled=false"
})
class ApplicationContextSmokeTests {
    private static final Path DATABASE = createDatabasePath();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + DATABASE.toAbsolutePath());
    }

    @Autowired ApplicationContext context;
    @Autowired JdbcTemplate jdbc;

    @Test
    void startsContainerWithAgentAndHealthBeans() {
        ChatClient plainChatClient = context.getBean("plainChatClient", ChatClient.class);
        ChatClient agentChatClient = context.getBean("agentChatClient", ChatClient.class);
        assertThat(context.getBean(ChatClient.class)).isSameAs(plainChatClient);
        assertThat(agentChatClient).isNotSameAs(plainChatClient);
        assertThat(context.getBean(HealthPlanningService.class)).isNotNull();
        assertThat(context.getBean(PantryTool.class)).isNotNull();
        assertThat(context.getBean(RecipeTool.class)).isNotNull();
        assertThat(context.getBean(WorkoutPlanTool.class)).isNotNull();
        assertThat(context.getBean(WeatherTool.class)).isNotNull();
        assertThat(context.getBean(RecipeChatService.class)).isNotNull();
        assertThat(context.getBean(ImageMessageHandler.class)).isNotNull();
        assertThat(context.getBean(VoiceReplyService.class)).isNotNull();
        assertThat(context.getBean(SubtitleVideoService.class)).isNotNull();
        assertThat(context.getBean(ReminderDispatchService.class)).isNotNull();
        assertThat(context.getBean(ReminderPushScheduler.class)).isNotNull();
        assertThat(context.getBean("reminderTaskScheduler")).isNotNull();
        assertThat(context.getBean(AgentLoopGuard.class)).isNotNull();
        assertThat(context.getBean(XiaohongshuMcpPublishService.class)).isNotNull();
        assertThat(context.getBean(BloggerWorkflowController.class)).isNotNull();
    }

    @Test
    void enablesForeignKeysAndCascadesPantryRows() {
        assertThat(jdbc.queryForObject("PRAGMA foreign_keys", Integer.class)).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO pantry_inventory(user_id,original_name,normalized_name,quantity,unit)
                VALUES (999999,'鸡蛋','鸡蛋',1,'个')
                """)).isInstanceOf(RuntimeException.class)
                .hasMessageContaining("FOREIGNKEY");

        jdbc.update("INSERT INTO bot_user(ilink_user_id) VALUES ('cascade-user')");
        Long userId = jdbc.queryForObject("SELECT id FROM bot_user WHERE ilink_user_id='cascade-user'", Long.class);
        jdbc.update("""
                INSERT INTO pantry_inventory(user_id,original_name,normalized_name,quantity,unit)
                VALUES (?,'鸡蛋','鸡蛋',1,'个')
                """, userId);
        jdbc.update("DELETE FROM bot_user WHERE id=?", userId);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pantry_inventory WHERE user_id=?", Integer.class, userId))
                .isZero();
    }

    private static Path createDatabasePath() {
        try {
            return Files.createTempFile("health-tools-context-", ".sqlite");
        } catch (java.io.IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
