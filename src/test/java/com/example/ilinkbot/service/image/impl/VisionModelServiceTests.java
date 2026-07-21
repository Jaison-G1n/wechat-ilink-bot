package com.example.ilinkbot.service.image.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.client.VisionModelClient;
import com.example.ilinkbot.config.VisionModelProperties;
import com.example.ilinkbot.model.image.ImagePayload;
import com.example.ilinkbot.model.image.VisionAnalysisResult;
import com.example.ilinkbot.model.multimodal.ModelChatRequest;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class VisionModelServiceTests {

    @Test
    void analyzeImageDoesNotCallHttpWhenBase64ExceedsLimit() {
        VisionModelClient client = mock(VisionModelClient.class);
        VisionModelProperties properties = properties();
        properties.setMaxBase64Length(4);
        VisionModelService service = new VisionModelService(properties, client);

        VisionAnalysisResult result = service.analyzeImage(payload(new byte[]{1, 2, 3, 4}), "prompt");

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo(VisionModelService.ERROR_IMAGE_TOO_LARGE_FOR_VISION);
        verify(client, never()).streamChatCompletion(any(ModelChatRequest.class), any(VisionModelProperties.class));
    }

    @Test
    void analyzeImageRejectsTinyImageBeforeHttp() {
        VisionModelClient client = mock(VisionModelClient.class);
        VisionModelService service = new VisionModelService(properties(), client);

        VisionAnalysisResult result = service.analyzeImage(new ImagePayload(new byte[]{1}, "png", "image/png", 10, 20, 1), "prompt");

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo(VisionModelService.ERROR_INVALID_IMAGE);
        verify(client, never()).streamChatCompletion(any(ModelChatRequest.class), any(VisionModelProperties.class));
    }

    @Test
    void analyzeImageTruncatesLongReply() {
        VisionModelClient client = mock(VisionModelClient.class);
        VisionModelProperties properties = properties();
        properties.setMaxReplyCharacters(5);
        when(client.streamChatCompletion(any(ModelChatRequest.class), any(VisionModelProperties.class)))
                .thenReturn(VisionAnalysisResult.success("123456789"));
        VisionModelService service = new VisionModelService(properties, client);

        VisionAnalysisResult result = service.analyzeImage(payload(new byte[]{1, 2, 3}), "prompt");

        assertThat(result.success()).isTrue();
        assertThat(result.content()).isEqualTo("1234…");
    }

    private VisionModelProperties properties() {
        VisionModelProperties properties = new VisionModelProperties();
        properties.setEnabled(true);
        properties.setApiKey("fake-test-key");
        properties.setBaseUrl("http://127.0.0.1/compatible-mode/v1");
        properties.setModel("qwen3.5-omni-plus-2026-03-15");
        properties.setConnectTimeout(Duration.ofSeconds(1));
        properties.setRequestTimeout(Duration.ofSeconds(1));
        properties.setMaxBase64Length(100);
        properties.setMaxReplyCharacters(2000);
        return properties;
    }

    private ImagePayload payload(byte[] bytes) {
        return new ImagePayload(bytes, "png", "image/png", 20, 20, bytes.length);
    }
}
