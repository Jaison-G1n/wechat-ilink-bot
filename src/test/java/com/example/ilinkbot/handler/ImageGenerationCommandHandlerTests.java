package com.example.ilinkbot.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.example.ilinkbot.config.ImageGenerationModelProperties;
import com.example.ilinkbot.intent.ImageGenerationIntentDetector;
import com.example.ilinkbot.model.image.generation.ImageGenerationResult;
import com.example.ilinkbot.service.image.ImageGenerationService;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class ImageGenerationCommandHandlerTests {

    private ThreadPoolTaskExecutor executor;

    @BeforeEach
    void setUp() {
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.initialize();
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    @Test
    void supportsConfiguredPrefixAndSubmitsPrompt() throws Exception {
        ImageGenerationService service = mock(ImageGenerationService.class);
        ImageGenerationModelProperties properties = properties();
        ImageGenerationCommandHandler handler = new ImageGenerationCommandHandler(service, new ImageGenerationIntentDetector(properties), properties, executor);

        ImageGenerationResult result = handler.handle("user-1", "生图： 一只猫 ");

        assertThat(handler.supports("生图：一只猫")).isTrue();
        assertThat(result.reply()).isEqualTo("正在生图中，请稍等一下。");
        waitUntilExecutorIdle();
        verify(service).generateAndSend("user-1", "一只猫", null);
    }

    @Test
    void emptyPromptReturnsUsageAndDoesNotSubmit() {
        ImageGenerationService service = mock(ImageGenerationService.class);
        ImageGenerationModelProperties properties = properties();
        ImageGenerationCommandHandler handler = new ImageGenerationCommandHandler(service, new ImageGenerationIntentDetector(properties), properties, executor);

        ImageGenerationResult result = handler.handle("user-1", "生图：");

        assertThat(result.reply()).contains("请在“生图：”后面写上");
        verify(service, never()).generateAndSend(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void normalTextIsNotSupported() {
        ImageGenerationModelProperties properties = properties();
        ImageGenerationCommandHandler handler = new ImageGenerationCommandHandler(
                mock(ImageGenerationService.class),
                new ImageGenerationIntentDetector(properties),
                properties,
                executor
        );

        assertThat(handler.supports("你好")).isFalse();
    }

    @Test
    void rejectedExecutorReturnsBusyReply() {
        ImageGenerationService service = mock(ImageGenerationService.class);
        ThreadPoolTaskExecutor rejectedExecutor = mock(ThreadPoolTaskExecutor.class);
        org.mockito.Mockito.doThrow(new TaskRejectedException("full"))
                .when(rejectedExecutor)
                .execute(ArgumentMatchers.any(Runnable.class));
        ImageGenerationModelProperties properties = properties();
        ImageGenerationCommandHandler handler = new ImageGenerationCommandHandler(service, new ImageGenerationIntentDetector(properties), properties, rejectedExecutor);

        ImageGenerationResult result = handler.handle("user-1", "生图：一只猫");

        assertThat(result.reply()).isEqualTo("现在的生图任务有点多，请稍后再试一次。");
        verify(service, never()).generateAndSend(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void naturalGenerateTextSubmitsImagePrompt() throws Exception {
        ImageGenerationService service = mock(ImageGenerationService.class);
        ImageGenerationModelProperties properties = properties();
        ImageGenerationCommandHandler handler = new ImageGenerationCommandHandler(service, new ImageGenerationIntentDetector(properties), properties, executor);

        ImageGenerationResult result = handler.handle("user-1", "帮我生成一张绫波丽的照片");

        assertThat(handler.supports("帮我生成一张绫波丽的照片")).isTrue();
        assertThat(result.reply()).isEqualTo("正在生图中，请稍等一下。");
        waitUntilExecutorIdle();
        verify(service).generateAndSend("user-1", "绫波丽的照片", null);
    }

    @Test
    void pronounPromptUsesRecentSubjectForSameUser() throws Exception {
        ImageGenerationService service = mock(ImageGenerationService.class);
        ImageGenerationModelProperties properties = properties();
        ImageGenerationCommandHandler handler = new ImageGenerationCommandHandler(service, new ImageGenerationIntentDetector(properties), properties, executor);

        handler.handle("user-1", "帮我生成一张绫波丽的照片");
        waitUntilExecutorIdle();
        handler.handle("user-1", "帮我生成一张她在沙滩上的照片");

        waitUntilExecutorIdle();
        verify(service).generateAndSend("user-1", "绫波丽的照片", null);
        verify(service).generateAndSend("user-1", "绫波丽在沙滩上的照片", null);
    }

    @Test
    void revisionPromptUsesLastGeneratedPrompt() throws Exception {
        ImageGenerationService service = mock(ImageGenerationService.class);
        ImageGenerationModelProperties properties = properties();
        ImageGenerationCommandHandler handler = new ImageGenerationCommandHandler(service, new ImageGenerationIntentDetector(properties), properties, executor);

        handler.handle("user-1", "帮我生成一张绫波丽的照片");
        waitUntilExecutorIdle();
        handler.handle("user-1", "把它改成在沙滩上");

        waitUntilExecutorIdle();
        verify(service).generateAndSend("user-1", "绫波丽的照片", null);
        verify(service).generateAndSend("user-1", "绫波丽的照片，改成在沙滩上", null);
    }

    @Test
    void sizeRevisionUsesLastPromptAndRequestedImageGenerationSize() throws Exception {
        ImageGenerationService service = mock(ImageGenerationService.class);
        ImageGenerationModelProperties properties = properties();
        ImageGenerationCommandHandler handler = new ImageGenerationCommandHandler(service, new ImageGenerationIntentDetector(properties), properties, executor);

        handler.handle("user-1", "帮我生成一张哥斯拉样子的小狗在摧毁日本的照片");
        waitUntilExecutorIdle();
        assertThat(handler.supports("user-1", "帮我把格式改成16:9")).isTrue();
        handler.handle("user-1", "帮我把格式改成16:9");

        waitUntilExecutorIdle();
        verify(service).generateAndSend("user-1", "哥斯拉样子的小狗在摧毁日本的照片", null);
        verify(service).generateAndSend("user-1", "哥斯拉样子的小狗在摧毁日本的照片", "1280*720");
    }

    @Test
    void revisionWithoutLastPromptIsNotSupported() {
        ImageGenerationModelProperties properties = properties();
        ImageGenerationCommandHandler handler = new ImageGenerationCommandHandler(
                mock(ImageGenerationService.class),
                new ImageGenerationIntentDetector(properties),
                properties,
                executor
        );

        assertThat(handler.supports("把它改成在沙滩上")).isFalse();
    }

    @Test
    void textGenerationHintsStillGoToLargeLanguageModel() {
        ImageGenerationModelProperties properties = properties();
        ImageGenerationCommandHandler handler = new ImageGenerationCommandHandler(
                mock(ImageGenerationService.class),
                new ImageGenerationIntentDetector(properties),
                properties,
                executor
        );

        assertThat(handler.supports("帮我生成日报")).isFalse();
        assertThat(handler.supports("帮我生成一段代码")).isFalse();
        assertThat(handler.supports("帮我生成一个文件")).isFalse();
        assertThat(handler.supports("帮我生成绫波丽")).isFalse();
    }

    private ImageGenerationModelProperties properties() {
        ImageGenerationModelProperties properties = new ImageGenerationModelProperties();
        properties.setEnabled(true);
        properties.setApiKey("fake-test-key");
        properties.setWorkspaceHost("http://127.0.0.1:1");
        properties.setPollInterval(Duration.ofMillis(1));
        properties.setTaskTimeout(Duration.ofMillis(20));
        properties.setMaxPromptLength(800);
        return properties;
    }

    private void waitUntilExecutorIdle() throws InterruptedException {
        long deadline = System.currentTimeMillis() + 1000;
        while (System.currentTimeMillis() < deadline) {
            if (executor.getActiveCount() == 0 && executor.getThreadPoolExecutor().getQueue().isEmpty()) {
                return;
            }
            Thread.sleep(10);
        }
    }
}
