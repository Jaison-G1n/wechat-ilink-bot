package com.example.ilinkbot.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.IlinkBotApplication;
import com.example.ilinkbot.service.chat.AgentLoopGuard;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(classes = IlinkBotApplication.class, properties = {
        "ilink.auto-start=false",
        "spring.ai.openai.api-key=test-key",
        "spring.ai.openai.chat.api-key=test-key",
        "vision.model.enabled=false",
        "image-generation.model.enabled=false",
        "tts.enabled=false",
        "llm.max-tool-iterations=3",
        "llm.agent-timeout=2s"
})
class SpringAiChatContextTests {

    private static final Path DATABASE = createDatabasePath();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + DATABASE.toAbsolutePath());
    }

    @Autowired ApplicationContext context;
    @Autowired LargeLanguageModelProperties llmProperties;

    @Test
    void plainChatClientBeanExists() {
        assertThat(context.getBean("plainChatClient", ChatClient.class)).isNotNull();
    }

    @Test
    void agentChatClientBeanExists() {
        assertThat(context.getBean("agentChatClient", ChatClient.class)).isNotNull();
    }

    @Test
    void plainChatClientIsPrimary() {
        ChatClient plainChatClient = context.getBean("plainChatClient", ChatClient.class);
        assertThat(context.getBean(ChatClient.class)).isSameAs(plainChatClient);
    }

    @Test
    void agentChatClientContainsToolRegistration() {
        ChatClient agentChatClient = context.getBean("agentChatClient", ChatClient.class);
        assertThat(toolRegistrationCount(agentChatClient)).isGreaterThan(0);
        assertThat(advisorNames(agentChatClient))
                .anyMatch(name -> name.contains("ToolCallingAdvisor"));
        assertThat(registeredToolCount(SpringAiChatConfig.class, "agentChatClient"))
                .isGreaterThanOrEqualTo(13);
    }

    @Test
    void plainChatClientHasNoTools() {
        ChatClient plainChatClient = context.getBean("plainChatClient", ChatClient.class);
        assertThat(toolRegistrationCount(plainChatClient)).isZero();
        assertThat(advisorNames(plainChatClient))
                .noneMatch(name -> name.contains("ToolCallingAdvisor"));
        assertThat(registeredToolCount(SpringAiChatConfig.class, "plainChatClient")).isZero();
    }

    @Test
    void agentLoopGuardBeanExists() {
        assertThat(context.getBean(AgentLoopGuard.class)).isNotNull();
    }

    @Test
    void agentLoopExecutorBeanExists() {
        assertThat(context.getBean("agentLoopExecutor", ThreadPoolExecutor.class)).isNotNull();
    }

    @Test
    void llmLoopSettingsCanBeOverridden() {
        assertThat(llmProperties.getMaxToolIterations()).isEqualTo(3);
        assertThat(llmProperties.getAgentTimeout()).isEqualTo(Duration.ofSeconds(2));
    }

    private static int toolRegistrationCount(ChatClient chatClient) {
        try {
            Object spec = requestSpec(chatClient);
            List<?> callbacks = (List<?>) spec.getClass().getMethod("getToolCallbacks").invoke(spec);
            List<?> providers = (List<?>) spec.getClass().getMethod("getToolCallbackProviders").invoke(spec);
            return callbacks.size() + providers.size();
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("cannot inspect chat client tools", exception);
        }
    }

    private static List<String> advisorNames(ChatClient chatClient) {
        try {
            Object spec = requestSpec(chatClient);
            List<?> advisors = (List<?>) spec.getClass().getMethod("getAdvisors").invoke(spec);
            return advisors.stream()
                    .map(advisor -> advisor.getClass().getSimpleName())
                    .toList();
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("cannot inspect chat client advisors", exception);
        }
    }

    private static Object requestSpec(ChatClient chatClient) throws ReflectiveOperationException {
        Field specField = chatClient.getClass().getDeclaredField("defaultChatClientRequest");
        specField.setAccessible(true);
        return specField.get(chatClient);
    }

    private static long registeredToolCount(Class<?> configClass, String methodName) {
        Method method = Arrays.stream(configClass.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals(methodName))
                .findFirst()
                .orElseThrow();
        return Arrays.stream(method.getParameterTypes())
                .filter(type -> type.getPackageName().startsWith("com.example.ilinkbot.tools"))
                .count();
    }

    private static Path createDatabasePath() {
        try {
            return Files.createTempFile("spring-ai-chat-context-", ".sqlite");
        } catch (java.io.IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
