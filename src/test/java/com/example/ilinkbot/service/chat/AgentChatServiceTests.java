package com.example.ilinkbot.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.db.enums.ChatMessageType;
import com.example.ilinkbot.db.enums.MessageDirection;
import com.example.ilinkbot.db.enums.MessageStatus;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class AgentChatServiceTests {

    private final ChatClient chatClient = mock(ChatClient.class);
    private final ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
    private final ChatClient.CallResponseSpec response = mock(ChatClient.CallResponseSpec.class);
    private final ChatMessagePersistenceService persistenceService = mock(ChatMessagePersistenceService.class);
    private final LargeLanguageModelProperties properties = properties();
    private final AgentChatService service = new AgentChatService(chatClient, properties, persistenceService);

    @BeforeEach
    void setUpChatClient() {
        when(chatClient.prompt()).thenReturn(request);
        when(request.messages(anyList())).thenReturn(request);
        when(request.toolContext(anyMap())).thenReturn(request);
        when(request.call()).thenReturn(response);
    }

    @Test
    void sendsCurrentMessageAndTrustedUserContextToSpringAi(CapturedOutput output) {
        when(response.content()).thenReturn("你好呀");

        String reply = service.chat("user-1", "你好", "msg-1");

        assertThat(reply).isEqualTo("你好呀");
        ArgumentCaptor<List<Message>> messages = messageCaptor();
        verify(request).messages(messages.capture());
        assertThat(messages.getValue())
                .extracting(Message::getMessageType, Message::getText)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(MessageType.USER, "你好"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> context = ArgumentCaptor.forClass(Map.class);
        verify(request).toolContext(context.capture());
        assertThat(context.getValue()).containsExactly(Map.entry(AgentChatService.USER_ID_CONTEXT_KEY, "user-1"));
        assertThat(output).contains("Spring AI agent request started");
        assertThat(output).contains("Spring AI agent request completed");
        assertThat(output).doesNotContain("user-1");
        assertThat(output).doesNotContain("你好");
    }

    @Test
    void includesRecentConversationAndExcludesCurrentPersistedInboundMessage() {
        when(persistenceService.findRecentTextConversation("user-1", null, 20)).thenReturn(List.of(
                message(1, MessageDirection.INBOUND, "南京邮电大学"),
                message(2, MessageDirection.OUTBOUND, "你想了解学校还是天气？"),
                message(3, MessageDirection.INBOUND, "那边天气咋样")
        ));
        when(response.content()).thenReturn("南京今天晴。 ");

        String reply = service.chat("user-1", "那边天气咋样", null);

        assertThat(reply).isEqualTo("南京今天晴。 ");
        ArgumentCaptor<List<Message>> messages = messageCaptor();
        verify(request).messages(messages.capture());
        assertThat(messages.getValue())
                .extracting(Message::getMessageType, Message::getText)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(MessageType.USER, "南京邮电大学"),
                        org.assertj.core.groups.Tuple.tuple(MessageType.ASSISTANT, "你想了解学校还是天气？"),
                        org.assertj.core.groups.Tuple.tuple(MessageType.USER, "那边天气咋样")
                );
    }

    @Test
    void historyFailureIsFailOpenAndStillCallsModel(CapturedOutput output) {
        when(persistenceService.findRecentTextConversation("user-1", "msg-2", 20))
                .thenThrow(new IllegalStateException("database unavailable"));
        when(response.content()).thenReturn("继续聊天");

        assertThat(service.chat("user-1", "你好", "msg-2")).isEqualTo("继续聊天");
        assertThat(output).contains("historyUnavailable=true");
        assertThat(output).doesNotContain("database unavailable");
    }

    @Test
    void missingApiKeyAndBlankMessageDoNotCallSpringAi() {
        properties.setApiKey("");

        assertThat(service.chat("user-1", "你好", "msg-1")).isEqualTo(LargeLanguageModelService.FALLBACK_REPLY);
        assertThat(service.chat("user-1", "  ", "msg-2")).isEqualTo("我还没有收到有效内容");
        verify(chatClient, never()).prompt();
    }

    @Test
    void emptyResponseAndRuntimeFailureReturnFallback() {
        when(response.content()).thenReturn(" ").thenThrow(new IllegalStateException("model unavailable"));

        assertThat(service.chat("user-1", "第一次", "msg-1"))
                .isEqualTo(LargeLanguageModelService.FALLBACK_REPLY);
        assertThat(service.chat("user-1", "第二次", "msg-2"))
                .isEqualTo(LargeLanguageModelService.FALLBACK_REPLY);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private ArgumentCaptor<List<Message>> messageCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(List.class);
    }

    private LargeLanguageModelProperties properties() {
        LargeLanguageModelProperties value = new LargeLanguageModelProperties();
        value.setApiKey("fake-key");
        value.setModel("qwen3.7-plus");
        value.setSystemPrompt("You are the normal chat assistant.");
        return value;
    }

    private ChatMessageRecord message(long id, MessageDirection direction, String content) {
        return new ChatMessageRecord(
                id,
                1,
                direction == MessageDirection.INBOUND ? "msg-" + id : null,
                direction,
                ChatMessageType.TEXT,
                content,
                direction == MessageDirection.INBOUND ? MessageStatus.RECEIVED : MessageStatus.SENT,
                null,
                OffsetDateTime.parse("2026-07-22T10:00:00+08:00").plusMinutes(id)
        );
    }
}
