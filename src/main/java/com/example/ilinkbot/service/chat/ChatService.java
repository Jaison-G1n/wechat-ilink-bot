package com.example.ilinkbot.service.chat;

public interface ChatService {

    String chat(String message);

    /** 使用文件规划专用系统提示词生成结构化内容。 */
    default String planFile(String message, String systemPrompt) {
        return chat(message);
    }

    default String voiceChat(String message) {
        return chat(message);
    }
}
