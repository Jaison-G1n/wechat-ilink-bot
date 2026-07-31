package com.example.ilinkbot.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.ilinkbot.config.AgentLoopConfiguration;
import com.example.ilinkbot.config.AgentLoopProperties;
import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;

class AgentMultiToolCallingTests {

    private final List<ThreadPoolExecutor> executors = new ArrayList<>();

    @AfterEach
    void shutdownExecutors() {
        executors.forEach(ThreadPoolExecutor::shutdownNow);
        executors.clear();
    }

    @Test
    void completesMultiToolLoopInOrder() {
        HealthPlanTools tools = new HealthPlanTools();
        RecordingAgentLoopGuard guard = new RecordingAgentLoopGuard(properties(10, Duration.ofSeconds(5)));
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(OpenAiChatOptions.builder().model("test-model").build());
        when(chatModel.call(any(Prompt.class))).thenReturn(
                toolCallResponse("healthTool", "{\"query\":\"健康数据\"}"),
                toolCallResponse("planTool", "{\"goal\":\"制定计划\"}"),
                textResponse("根据数据，你今天适合适度运动并控制碳水摄入。")
        );

        AgentChatService service = service(chatClient(chatModel, guard, tools), guard, properties(10, Duration.ofSeconds(5)));
        String reply = service.chat("wx-user", "帮我查询健康数据并制定计划", null);

        assertThat(reply).isEqualTo("根据数据，你今天适合适度运动并控制碳水摄入。");
        AgentLoopGuard.LoopResult loopResult = guard.lastResult();
        assertThat(loopResult).isNotNull();
        assertThat(loopResult.iterations()).isEqualTo(2);
        assertThat(loopResult.toolCalls()).isEqualTo(2);
        assertThat(loopResult.limitReached()).isFalse();
        assertThat(loopResult.toolNames()).containsExactly("healthTool", "planTool");
        assertThat(tools.invocations()).containsExactly("healthTool", "planTool");
        verify(chatModel, times(3)).call(any(Prompt.class));
    }

    @Test
    void toolFailureBecomesModelFeedbackAndStopsLoop() {
        HealthPlanTools tools = new HealthPlanTools();
        tools.failOn("healthTool");
        RecordingAgentLoopGuard guard = new RecordingAgentLoopGuard(properties(10, Duration.ofSeconds(5)));
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(OpenAiChatOptions.builder().model("test-model").build());
        when(chatModel.call(any(Prompt.class))).thenReturn(
                toolCallResponse("healthTool", "{\"query\":\"健康数据\"}"),
                textResponse("工具暂不可用，我已收到你的请求。")
        );

        AgentChatService service = service(chatClient(chatModel, guard, tools), guard, properties(10, Duration.ofSeconds(5)));
        String reply = service.chat("wx-user", "查询健康数据", null);

        assertThat(reply).isEqualTo("工具暂不可用，我已收到你的请求。");
        assertThat(tools.invocations()).containsExactly("healthTool");
        assertThat(guard.lastResult()).isNotNull();
        assertThat(guard.lastResult().iterations()).isEqualTo(1);
        assertThat(guard.lastResult().limitReached()).isFalse();
        verify(chatModel, times(2)).call(any(Prompt.class));
    }

    @Test
    void toolErrorEscalationReturnsSafeToolError() {
        RecordingAgentLoopGuard guard = new RecordingAgentLoopGuard(properties(10, Duration.ofSeconds(5)));
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(OpenAiChatOptions.builder().model("test-model").build());
        ToolDefinition definition = ToolDefinition.builder()
                .name("toolA")
                .description("工具A")
                .inputSchema("{}")
                .build();
        when(chatModel.call(any(Prompt.class)))
                .thenThrow(new ToolExecutionException(definition, new RuntimeException("toolA failed")));

        Logger logger = (Logger) LoggerFactory.getLogger(AgentChatService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            AgentChatService service = service(
                    chatClient(chatModel, guard, new SequenceTools()),
                    guard,
                    properties(10, Duration.ofSeconds(5))
            );
            String reply = service.chat("wx-user", "查询", null);

            assertThat(reply).isEqualTo(AgentChatService.TOOL_ERROR_REPLY);
        } finally {
            logger.detachAppender(appender);
        }
        assertThat(appender.list)
                .anyMatch(event -> event.getFormattedMessage().contains("failureCode=AGENT_TOOL_ERROR"));
        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void loopLimitStopsThirdToolCall() {
        SequenceTools tools = new SequenceTools();
        RecordingAgentLoopGuard guard = new RecordingAgentLoopGuard(properties(2, Duration.ofSeconds(5)));
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.getOptions()).thenReturn(OpenAiChatOptions.builder().model("test-model").build());
        when(chatModel.call(any(Prompt.class))).thenReturn(
                toolCallResponse("toolA", "{\"input\":\"a\"}"),
                toolCallResponse("toolB", "{\"input\":\"b\"}"),
                toolCallResponse("toolC", "{\"input\":\"c\"}")
        );

        AgentChatService service = service(chatClient(chatModel, guard, tools), guard, properties(2, Duration.ofSeconds(5)));
        String reply = service.chat("wx-user", "执行计划", null);

        assertThat(reply).isEqualTo(AgentChatService.TOOL_LIMIT_REPLY);
        AgentLoopGuard.LoopResult loopResult = guard.lastResult();
        assertThat(loopResult).isNotNull();
        assertThat(loopResult.limitReached()).isTrue();
        assertThat(loopResult.iterations()).isGreaterThanOrEqualTo(2);
        assertThat(tools.invocations()).containsExactly("toolA", "toolB");
        verify(chatModel, times(3)).call(any(Prompt.class));
    }

    private static ChatClient chatClient(ChatModel chatModel, AgentLoopGuard guard, Object tools) {
        return ChatClient.builder(chatModel)
                .defaultAdvisors(ToolCallingAdvisor.builder()
                        .toolExecutionEligibilityChecker(guard)
                        .build())
                .defaultTools(tools)
                .build();
    }

    private AgentChatService service(
            ChatClient agentChatClient,
            AgentLoopGuard guard,
            LargeLanguageModelProperties properties
    ) {
        ChatMessagePersistenceService persistence = mock(ChatMessagePersistenceService.class);
        when(persistence.findRecentTextConversation(anyString(), any(), anyInt())).thenReturn(List.of());
        ThreadPoolExecutor executor = executor(2, 8);
        return new AgentChatService(
                agentChatClient,
                mock(ChatClient.class),
                properties,
                persistence,
                guard,
                executor
        );
    }

    private ThreadPoolExecutor executor(int corePoolSize, int queueCapacity) {
        AgentLoopProperties loopProperties = new AgentLoopProperties();
        loopProperties.setCorePoolSize(corePoolSize);
        loopProperties.setMaxPoolSize(corePoolSize);
        loopProperties.setQueueCapacity(queueCapacity);
        ThreadPoolExecutor executor = new AgentLoopConfiguration().agentLoopExecutor(loopProperties);
        executors.add(executor);
        return executor;
    }

    private static LargeLanguageModelProperties properties(int maxToolIterations, Duration agentTimeout) {
        LargeLanguageModelProperties properties = new LargeLanguageModelProperties();
        properties.setApiKey("test-key");
        properties.setModel("agent-model");
        properties.setPlainModel("plain-model");
        properties.setMaxToolIterations(maxToolIterations);
        properties.setAgentTimeout(agentTimeout);
        return properties;
    }

    private static ChatResponse toolCallResponse(String toolName, String arguments) {
        AssistantMessage.ToolCall call = new AssistantMessage.ToolCall(
                "id-" + toolName, "function", toolName, arguments
        );
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder()
                .toolCalls(List.of(call))
                .build())));
    }

    private static ChatResponse textResponse(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    static final class RecordingAgentLoopGuard extends AgentLoopGuard {

        private volatile AgentLoopGuard.LoopResult lastResult;

        RecordingAgentLoopGuard(LargeLanguageModelProperties properties) {
            super(properties);
        }

        @Override
        public AgentLoopGuard.LoopResult end() {
            lastResult = super.end();
            return lastResult;
        }

        AgentLoopGuard.LoopResult lastResult() {
            return lastResult;
        }
    }

    static final class HealthPlanTools {

        private final List<String> invocations = Collections.synchronizedList(new ArrayList<>());
        private volatile String failTool;

        @Tool(name = "healthTool", description = "查询健康数据")
        public HealthData healthTool(@ToolParam(description = "查询内容") String query) {
            recordInvocation("healthTool");
            return new HealthData("心率72次/分", "睡眠7小时");
        }

        @Tool(name = "planTool", description = "制定健康计划")
        public PlanData planTool(@ToolParam(description = "计划目标") String goal) {
            recordInvocation("planTool");
            return new PlanData("适度运动30分钟，控制碳水摄入");
        }

        void failOn(String toolName) {
            this.failTool = toolName;
        }

        List<String> invocations() {
            return List.copyOf(invocations);
        }

        private void recordInvocation(String toolName) {
            invocations.add(toolName);
            if (toolName.equals(failTool)) {
                throw new IllegalStateException("tool " + toolName + " failed");
            }
        }

        record HealthData(String heartRate, String sleep) {
        }

        record PlanData(String plan) {
        }
    }

    static final class SequenceTools {

        private final List<String> invocations = Collections.synchronizedList(new ArrayList<>());

        @Tool(name = "toolA", description = "工具A")
        public ToolResult toolA(@ToolParam(description = "参数") String input) {
            invocations.add("toolA");
            return new ToolResult("A");
        }

        @Tool(name = "toolB", description = "工具B")
        public ToolResult toolB(@ToolParam(description = "参数") String input) {
            invocations.add("toolB");
            return new ToolResult("B");
        }

        @Tool(name = "toolC", description = "工具C")
        public ToolResult toolC(@ToolParam(description = "参数") String input) {
            invocations.add("toolC");
            return new ToolResult("C");
        }

        List<String> invocations() {
            return List.copyOf(invocations);
        }

        record ToolResult(String value) {
        }
    }
}
