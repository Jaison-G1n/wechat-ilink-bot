package com.example.ilinkbot.bot;

import com.example.ilinkbot.exception.BotException;
import com.example.ilinkbot.handler.MessageHandler;
import com.example.ilinkbot.model.Message;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.exception.ILinkException;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.TextItem;
import com.github.wechat.ilink.sdk.core.model.WeixinMessage;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class WechatBotService {

    private final ILinkClient client;

    private final MessageHandler messageHandler;

    @Value("${ilink.auto-start:true}")
    private boolean autoStart;

    @PostConstruct
    public void start() {
        if (!autoStart) {
            log.info("微信机器人自动启动已关闭");
            return;
        }

        log.info("微信机器人启动");
        try {
            String qrCode = client.executeLogin();
            log.info("请使用微信扫码登录:\n{}", qrCode);
        } catch (ILinkException e) {
            log.error("iLink 登录异常", e);
            throw new BotException("iLink 登录异常", e);
        } catch (RuntimeException e) {
            log.error("微信机器人启动失败", e);
            throw new BotException("微信机器人启动失败", e);
        }
    }

    public void handleMessages(List<WeixinMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }

        messages.forEach(this::handleIncomingMessage);
    }

    public void sendMessage(String userId, String text) {
        try {
            client.sendText(userId, text);
            log.info("发送回复 {}", text);
        } catch (ILinkException e) {
            log.error("iLink 发送消息异常 userId={} text={}", userId, text, e);
        } catch (IOException e) {
            log.error("发送消息 IO 异常 userId={} text={}", userId, text, e);
        }
    }

    private void handleIncomingMessage(WeixinMessage weixinMessage) {
        Message message = toMessage(weixinMessage);
        if (!StringUtils.hasText(message.getUserId()) || !StringUtils.hasText(message.getContent())) {
            return;
        }

        log.info("收到消息 userId={} content={}", message.getUserId(), message.getContent());
        String reply = messageHandler.handle(message.getContent());
        if (StringUtils.hasText(reply)) {
            sendMessage(message.getUserId(), reply);
        }
    }

    private Message toMessage(WeixinMessage weixinMessage) {
        Message message = new Message();
        message.setUserId(weixinMessage.getFrom_user_id());
        message.setContent(extractTextContent(weixinMessage));
        return message;
    }

    private String extractTextContent(WeixinMessage message) {
        List<MessageItem> items = message.getItem_list();
        if (items == null || items.isEmpty()) {
            return "";
        }

        return items.stream()
                .map(MessageItem::getText_item)
                .filter(Objects::nonNull)
                .map(TextItem::getText)
                .filter(StringUtils::hasText)
                .collect(Collectors.joining("\n"));
    }
}
