package com.example.ilinkbot.service;


import com.example.ilinkbot.client.ChatModelClient;
import com.example.ilinkbot.config.properties.DeepSeekProperties;
import com.example.ilinkbot.model.chat.ChatMessage;
import com.example.ilinkbot.repository.ConversationRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/** 组合系统提示词、历史消息和当前问题，并持久化完整的一问一答。 */
@Service
public class ChatService {

    // 同一用户的消息必须按顺序读写历史；分段锁避免为无限用户永久保存锁对象。
    private static final int LOCK_STRIPES = 64;

    private final ConversationRepository repository;
    private final ChatModelClient modelClient;
    private final DeepSeekProperties config;
    private final Object[] userLocks = new Object[LOCK_STRIPES];

    /** 注入历史仓库、模型客户端和聊天配置，并初始化用户分段锁。 */
    public ChatService(
            ConversationRepository repository,
            ChatModelClient modelClient,
            DeepSeekProperties config) {
        this.repository = repository;
        this.modelClient = modelClient;
        this.config = config;
        for (int i = 0; i < userLocks.length; i++) {
            userLocks[i] = new Object();
        }
    }

    /** 使用默认系统提示词完成一轮对话。 */
    public String chat(String userId, String message) throws IOException {
        return chat(userId, message, config.systemPrompt());
    }

    /** 组合指定系统提示词、最近历史和当前消息，调用模型并保存问答。 */
    public String chat(String userId, String message, String systemPrompt) throws IOException {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("message must not be blank");
        }

        synchronized (lockFor(userId)) {
            // system 始终放在最前面，历史按时间正序排列，当前问题最后加入。
            List<ChatMessage> requestMessages = new ArrayList<>();
            requestMessages.add(ChatMessage.system(systemPrompt));
            requestMessages.addAll(
                    repository.loadRecentHistory(userId, config.maxHistoryRounds()));
            requestMessages.add(ChatMessage.user(message));

            // 只有模型成功返回后才保存双方消息，避免留下没有回答的半轮对话。
            String answer = modelClient.chat(List.copyOf(requestMessages));
            repository.saveExchange(userId, message, answer);
            return answer;
        }
    }

    /** 保存非普通文本链路产生的一问一答，例如图片生成记录。 */
    public void recordExchange(String userId, String userMessage, String assistantMessage) {
        synchronized (lockFor(userId)) {
            repository.saveExchange(userId, userMessage, assistantMessage);
        }
    }

    /** 根据 userId 选择稳定的分段锁，保证同一用户消息按顺序处理。 */
    private Object lockFor(String userId) {
        return userLocks[Math.floorMod(userId.hashCode(), userLocks.length)];
    }
}
