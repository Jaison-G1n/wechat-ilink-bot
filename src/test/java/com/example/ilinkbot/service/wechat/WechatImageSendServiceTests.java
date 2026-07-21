package com.example.ilinkbot.service.wechat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.example.ilinkbot.model.image.generation.GeneratedImage;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.junit.jupiter.api.Test;

class WechatImageSendServiceTests {

    @Test
    void sendsImageWithSdkMemoryApi() throws Exception {
        ILinkClient client = mock(ILinkClient.class);
        WechatImageSendService service = new WechatImageSendService(client);
        byte[] bytes = new byte[]{1, 2, 3};
        GeneratedImage image = new GeneratedImage(bytes, "png", "image/png", 10, 10, 3, "https://example.com/generated.png");

        service.sendImage("user-1", image);

        verify(client).sendImage("user-1", bytes, "generated-image.png", null);
    }
}
