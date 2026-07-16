package com.example.ilinkbot.bot;

import com.example.ilinkbot.handler.MessageHandler;
import com.example.ilinkbot.model.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class WechatBotService {

    private static final Logger log = LoggerFactory.getLogger(WechatBotService.class);

    private final MessageHandler messageHandler;

    public WechatBotService(MessageHandler messageHandler) {
        this.messageHandler = messageHandler;
    }

    public void start() {
        log.info("Wechat bot skeleton started.");
    }

    public void sendMessage(String userId, String text) {
        log.info("Send message skeleton. userId={}, text={}", userId, text);
    }

    public void handleIncomingMessage(Message message) {
        String reply = messageHandler.handle(message.getContent());
        if (StringUtils.hasText(reply)) {
            sendMessage(message.getUserId(), reply);
        }
    }
}
