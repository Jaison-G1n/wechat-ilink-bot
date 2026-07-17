package com.example.ilinkbot.service;

import com.example.ilinkbot.deepseek.ChatModelClient;
import com.example.ilinkbot.deepseek.DeepSeekConfig;
import com.example.ilinkbot.model.ChatMessage;
import com.example.ilinkbot.repository.ConversationRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class ChatService {

    private static final int LOCK_STRIPES = 64;

    private final ConversationRepository repository;
    private final ChatModelClient modelClient;
    private final DeepSeekConfig config;
    private final Object[] userLocks = new Object[LOCK_STRIPES];

    public ChatService(
            ConversationRepository repository,
            ChatModelClient modelClient,
            DeepSeekConfig config) {
        this.repository = repository;
        this.modelClient = modelClient;
        this.config = config;
        for (int i = 0; i < userLocks.length; i++) {
            userLocks[i] = new Object();
        }
    }

    public String chat(String userId, String message) throws IOException {
        return chat(userId, message, config.systemPrompt());
    }

    public String chat(String userId, String message, String systemPrompt) throws IOException {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("message must not be blank");
        }

        synchronized (lockFor(userId)) {
            List<ChatMessage> requestMessages = new ArrayList<>();
            requestMessages.add(ChatMessage.system(systemPrompt));
            requestMessages.addAll(
                    repository.loadRecentHistory(userId, config.maxHistoryRounds()));
            requestMessages.add(ChatMessage.user(message));

            String answer = modelClient.chat(List.copyOf(requestMessages));
            repository.saveExchange(userId, message, answer);
            return answer;
        }
    }

    public void recordExchange(String userId, String userMessage, String assistantMessage) {
        synchronized (lockFor(userId)) {
            repository.saveExchange(userId, userMessage, assistantMessage);
        }
    }

    private Object lockFor(String userId) {
        return userLocks[Math.floorMod(userId.hashCode(), userLocks.length)];
    }
}
