package com.example.ilinkbot.service.conversation;

/**
 * follow-up 提案的跨实例执行 SPI：按 type 找到 handler，用持久化的 actionName + payload 重建执行。
 * handler 不得依赖 FollowUpConversationService，避免循环依赖。
 */
public interface FollowUpActionHandler {

    /** 对应的 follow-up type（如 IMAGE_DISCOVERY / DINNER_RECIPE_INSTRUCTIONS / SUBTITLE_VIDEO_CONFIRMATION）。 */
    String followUpType();

    /** 执行用户在提案里选中的动作，payload 为注册时持久化的 JSON。 */
    String execute(String userId, String actionName, String payloadJson);
}
