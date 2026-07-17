package com.example.ilinkbot.handler;

import com.example.ilinkbot.service.ChatService;
import java.io.IOException;

public class MessageHandler {

    private final ChatService chatService;

    public MessageHandler(ChatService chatService) {
        this.chatService = chatService;
    }

    public String handle(String userId, String text) throws IOException {
        return chatService.chat(userId, text);
    }
}
