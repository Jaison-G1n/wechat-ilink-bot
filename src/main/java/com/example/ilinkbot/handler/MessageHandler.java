package com.example.ilinkbot.handler;

import com.example.ilinkbot.service.chat.ChatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class MessageHandler {

    private final ChatService chatService;

    public String handle(String message) {
        if (!StringUtils.hasText(message)) {
            return "我还没有收到有效内容";
        }

        log.info("用户消息: {}", message);
        return chatService.chat(message);
    }
}
