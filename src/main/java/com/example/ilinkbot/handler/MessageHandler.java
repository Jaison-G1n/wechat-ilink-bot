package com.example.ilinkbot.handler;

import com.example.ilinkbot.service.ChatService;
import org.springframework.stereotype.Service;

@Service
public class MessageHandler {

    private final ChatService chatService;

    public MessageHandler(ChatService chatService) {
        this.chatService = chatService;
    }

    public String handle(String text) {
        if ("你好".equals(text)) {
            return "你好，我是机器人";
        }

        return chatService.chat(text);
    }
}
