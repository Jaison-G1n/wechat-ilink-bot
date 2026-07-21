package com.example.ilinkbot.service.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.image.ImageDownloadResult;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.ImageItem;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ImageMessageServiceTests {

    @Test
    void downloadAndInspectReturnsImageInfoForValidPng() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        MessageItem item = imageItem();
        when(client.downloadImageFromMessageItem(item)).thenReturn(pngBytes(10, 20));
        ImageMessageService service = service(client, 10 * 1024 * 1024);

        ImageDownloadResult result = service.downloadAndInspect("user-1", item);

        assertThat(result.success()).isTrue();
        assertThat(result.format()).isEqualToIgnoringCase("png");
        assertThat(result.width()).isEqualTo(10);
        assertThat(result.height()).isEqualTo(20);
        assertThat(result.size()).isPositive();
        assertThat(result.payload()).isNotNull();
        assertThat(result.payload().bytes()).isNotEmpty();
        assertThat(result.payload().mimeType()).isEqualTo("image/png");
        verify(client, times(1)).downloadImageFromMessageItem(item);
    }

    @Test
    void downloadAndInspectFailsForEmptyBytes() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        MessageItem item = imageItem();
        when(client.downloadImageFromMessageItem(item)).thenReturn(new byte[0]);
        ImageMessageService service = service(client, 10 * 1024 * 1024);

        ImageDownloadResult result = service.downloadAndInspect("user-1", item);

        assertThat(result.success()).isFalse();
        assertThat(result.message()).isEqualTo("图片内容为空");
        verify(client, times(1)).downloadImageFromMessageItem(item);
    }

    @Test
    void downloadAndInspectFailsForNonImageBytes() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        MessageItem item = imageItem();
        when(client.downloadImageFromMessageItem(item)).thenReturn("not an image".getBytes());
        ImageMessageService service = service(client, 10 * 1024 * 1024);

        ImageDownloadResult result = service.downloadAndInspect("user-1", item);

        assertThat(result.success()).isFalse();
        assertThat(result.message()).isEqualTo("图片格式无法识别");
        verify(client, times(1)).downloadImageFromMessageItem(item);
    }

    @Test
    void downloadAndInspectFailsBeforeParsingWhenImageIsTooLarge() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        MessageItem item = imageItem();
        byte[] bytes = pngBytes(10, 20);
        when(client.downloadImageFromMessageItem(item)).thenReturn(bytes);
        ImageMessageService service = service(client, bytes.length - 1L);

        ImageDownloadResult result = service.downloadAndInspect("user-1", item);

        assertThat(result.success()).isFalse();
        assertThat(result.message()).isEqualTo("图片大小超过限制");
        assertThat(result.size()).isEqualTo(bytes.length);
        verify(client, times(1)).downloadImageFromMessageItem(item);
    }

    private ImageMessageService service(ILinkClient client, long maxSizeBytes) {
        ImageMessageService service = new ImageMessageService(client);
        ReflectionTestUtils.setField(service, "maxSizeBytes", maxSizeBytes);
        return service;
    }

    private MessageItem imageItem() {
        MessageItem item = new MessageItem();
        item.setImage_item(new ImageItem());
        return item;
    }

    private byte[] pngBytes(int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
