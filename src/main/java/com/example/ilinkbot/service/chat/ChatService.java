package com.example.ilinkbot.service.chat;

public interface ChatService {

    String chat(String message);

    default String voiceChat(String message) {
        return chat(message);
    }
}
