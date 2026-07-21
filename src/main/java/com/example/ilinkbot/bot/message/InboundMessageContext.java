package com.example.ilinkbot.bot.message;

public record InboundMessageContext(String userId, String platformMessageId, Long inboundMessageId, String turnId, String contextToken) {
}
