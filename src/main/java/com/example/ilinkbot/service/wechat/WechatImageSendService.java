package com.example.ilinkbot.service.wechat;

import com.example.ilinkbot.model.image.generation.GeneratedImage;
import com.github.wechat.ilink.sdk.ILinkClient;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class WechatImageSendService {

    private final WechatInteractionService wechatInteractionService;

    private final ILinkClient client;

    @Autowired
    public WechatImageSendService(WechatInteractionService wechatInteractionService) {
        this.wechatInteractionService = wechatInteractionService;
        this.client = null;
    }

    public WechatImageSendService(ILinkClient client) {
        this.wechatInteractionService = null;
        this.client = client;
    }

    public boolean sendImage(String userId, GeneratedImage image) {
        String fileName = "generated-image." + image.format();
        boolean sent = sendImageInternal(userId, image, fileName);
        if (sent) {
            log.info("Generated image sent userId={} format={} size={}", userId, image.format(), image.size());
        }
        return sent;
    }

    public void sendText(String userId, String text) {
        if (wechatInteractionService != null) {
            wechatInteractionService.sendText(userId, text);
            return;
        }
        try {
            client.sendText(userId, text);
        } catch (IOException | RuntimeException e) {
            log.error("Generated image text fallback send failed userId={}", userId, e);
        }
    }

    private boolean sendImageInternal(String userId, GeneratedImage image, String fileName) {
        if (wechatInteractionService != null) {
            return wechatInteractionService.sendImage(userId, image, fileName, null);
        }
        try {
            client.sendImage(userId, image.bytes(), fileName, null);
            return true;
        } catch (IOException | RuntimeException e) {
            log.error("Generated image send failed userId={}", userId, e);
            return false;
        }
    }
}
