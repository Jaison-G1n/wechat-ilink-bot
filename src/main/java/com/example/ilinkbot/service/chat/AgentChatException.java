package com.example.ilinkbot.service.chat;

public class AgentChatException extends RuntimeException {

    private final AgentFailureCode failureCode;
    private final String userMessage;
    private final AgentLoopGuard.LoopResult loopResult;

    public AgentChatException(AgentFailureCode failureCode, String userMessage) {
        this(failureCode, userMessage, null, null);
    }

    public AgentChatException(AgentFailureCode failureCode, String userMessage, Throwable cause) {
        this(failureCode, userMessage, null, cause);
    }

    public AgentChatException(
            AgentFailureCode failureCode,
            String userMessage,
            AgentLoopGuard.LoopResult loopResult,
            Throwable cause
    ) {
        super(userMessage, cause);
        this.failureCode = failureCode;
        this.userMessage = userMessage;
        this.loopResult = loopResult;
    }

    public AgentFailureCode failureCode() {
        return failureCode;
    }

    public String userMessage() {
        return userMessage;
    }

    public AgentLoopGuard.LoopResult loopResult() {
        return loopResult;
    }
}
