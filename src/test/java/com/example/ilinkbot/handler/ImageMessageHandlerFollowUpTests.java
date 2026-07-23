package com.example.ilinkbot.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.bot.message.InboundMessageContext;
import com.example.ilinkbot.model.image.ImageDownloadResult;
import com.example.ilinkbot.model.image.ImagePayload;
import com.example.ilinkbot.model.image.VisionAnalysisResult;
import com.example.ilinkbot.service.conversation.FollowUpConversationService;
import com.example.ilinkbot.service.image.ImageMessageService;
import com.example.ilinkbot.service.image.InboundImagePersistenceService;
import com.example.ilinkbot.service.image.VisionService;
import com.example.ilinkbot.storage.MediaStorageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.wechat.ilink.sdk.core.model.ImageItem;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

class ImageMessageHandlerFollowUpTests {

    @TempDir
    Path tempDirectory;

    @Test
    void imageWithoutInstructionRegistersGenericFollowUpAndConfirmationReusesStoredImage() throws Exception {
        ImageMessageService imageMessageService = mock(ImageMessageService.class);
        VisionService visionService = mock(VisionService.class);
        InboundImagePersistenceService persistenceService = mock(InboundImagePersistenceService.class);
        MediaStorageService storageService = mock(MediaStorageService.class);
        FollowUpConversationService followUpService = new FollowUpConversationService(Duration.ofMinutes(10));
        ImagePayload payload = payload(new byte[]{1, 2, 3});
        MessageItem item = imageItem();
        Path storedPath = tempDirectory.resolve("stored.png");
        Files.write(storedPath, payload.bytes());
        when(imageMessageService.downloadAndInspect("user-1", item)).thenReturn(downloaded(payload));
        when(persistenceService.persist(org.mockito.ArgumentMatchers.any(), eq(payload)))
                .thenReturn(Optional.of("2026-07-22/image/stored.png"));
        when(storageService.resolve("2026-07-22/image/stored.png")).thenReturn(storedPath);
        when(visionService.analyzeImage(org.mockito.ArgumentMatchers.any(), anyString())).thenAnswer(invocation -> {
            String prompt = invocation.getArgument(1);
            if (prompt.contains("只输出一个 JSON 对象")) {
                return VisionAnalysisResult.success("""
                        {"summary":"这是一张 Spring Boot 报错截图","suggestions":[
                          {"action":"DIAGNOSE_ERROR","label":"定位原因并给出修改步骤"}
                        ]}
                        """);
            }
            if (prompt.contains("分析报错截图")) {
                return VisionAnalysisResult.success("核心错误是数据库迁移失败，建议检查 V4 脚本。");
            }
            return VisionAnalysisResult.failure("UNEXPECTED_PROMPT", "unexpected prompt");
        });
        ImageMessageHandler handler = handler(
                imageMessageService,
                visionService,
                persistenceService,
                followUpService,
                storageService
        );

        String firstReply = handler.handle(context(), item, null);
        String confirmedReply = followUpService.handle("user-1", "是").orElseThrow();

        assertThat(firstReply).isEqualTo("这是一张 Spring Boot 报错截图\n\n要我帮你定位原因并给出修改步骤吗？");
        assertThat(confirmedReply).contains("数据库迁移失败", "V4");
        verify(storageService).resolve("2026-07-22/image/stored.png");
    }

    @Test
    void imageWithExplicitInstructionRunsDirectlyWithoutRegisteringConfirmation() {
        ImageMessageService imageMessageService = mock(ImageMessageService.class);
        VisionService visionService = mock(VisionService.class);
        InboundImagePersistenceService persistenceService = mock(InboundImagePersistenceService.class);
        MediaStorageService storageService = mock(MediaStorageService.class);
        FollowUpConversationService followUpService = new FollowUpConversationService(Duration.ofMinutes(10));
        ImagePayload payload = payload(new byte[]{1, 2, 3});
        MessageItem item = imageItem();
        when(imageMessageService.downloadAndInspect("user-1", item)).thenReturn(downloaded(payload));
        when(persistenceService.persist(org.mockito.ArgumentMatchers.any(), eq(payload))).thenReturn(Optional.empty());
        when(visionService.analyzeImage(eq(payload), org.mockito.ArgumentMatchers.contains("这个报错怎么修")))
                .thenReturn(VisionAnalysisResult.success("请检查数据库连接配置。"));
        ImageMessageHandler handler = handler(
                imageMessageService,
                visionService,
                persistenceService,
                followUpService,
                storageService
        );

        String reply = handler.handle(context(), item, "这个报错怎么修");

        assertThat(reply).isEqualTo("请检查数据库连接配置。");
        assertThat(followUpService.handle("user-1", "是")).isEmpty();
        verify(storageService, never()).resolve(anyString());
    }

    private ImageMessageHandler handler(
            ImageMessageService imageMessageService,
            VisionService visionService,
            InboundImagePersistenceService persistenceService,
            FollowUpConversationService followUpService,
            MediaStorageService storageService
    ) {
        ImageMessageHandler handler = new ImageMessageHandler(
                imageMessageService,
                visionService,
                persistenceService,
                followUpService,
                storageService,
                new ObjectMapper()
        );
        ReflectionTestUtils.setField(handler, "imagePrompt", "分析图片");
        return handler;
    }

    private InboundMessageContext context() {
        return new InboundMessageContext("user-1", "message-1", 1L, "turn-1", "context-1");
    }

    private MessageItem imageItem() {
        MessageItem item = new MessageItem();
        item.setImage_item(new ImageItem());
        return item;
    }

    private ImagePayload payload(byte[] bytes) {
        return new ImagePayload(bytes, "png", "image/png", 20, 20, bytes.length);
    }

    private ImageDownloadResult downloaded(ImagePayload payload) {
        return new ImageDownloadResult(true, payload.format(), payload.width(), payload.height(), payload.size(), "图片下载成功", payload);
    }
}
