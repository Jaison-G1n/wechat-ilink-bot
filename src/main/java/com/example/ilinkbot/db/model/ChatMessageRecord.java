package com.example.ilinkbot.db.model;

import com.example.ilinkbot.db.enums.ChatMessageType;
import com.example.ilinkbot.db.enums.MessageDirection;
import com.example.ilinkbot.db.enums.MessageStatus;
import java.time.OffsetDateTime;

public record ChatMessageRecord(
        long id,
        long userId,
        String externalMessageId,
        MessageDirection direction,
        ChatMessageType messageType,
        String content,
        MessageStatus status,
        String errorMessage,
        OffsetDateTime createdAt
) {
}
