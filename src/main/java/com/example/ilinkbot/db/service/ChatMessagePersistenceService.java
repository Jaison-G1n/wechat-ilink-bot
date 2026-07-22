package com.example.ilinkbot.db.service;

import com.example.ilinkbot.db.enums.ChatMessageType;
import com.example.ilinkbot.db.enums.MessageDirection;
import com.example.ilinkbot.db.enums.MessageStatus;
import com.example.ilinkbot.db.model.BotUserRecord;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import com.example.ilinkbot.db.repository.ChatMessageRepository;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ChatMessagePersistenceService {

    private final BotUserPersistenceService botUserPersistenceService;

    private final ChatMessageRepository chatMessageRepository;

    @Transactional
    public ChatMessageRecord saveInboundText(String ilinkUserId, String content) {
        BotUserRecord user = botUserPersistenceService.findOrCreate(ilinkUserId);
        return chatMessageRepository.insert(
                user.id(),
                null,
                MessageDirection.INBOUND,
                ChatMessageType.TEXT,
                content,
                MessageStatus.RECEIVED,
                null
        );
    }

    @Transactional
    public Optional<ChatMessageRecord> saveInboundIfAbsent(String ilinkUserId, String platformMessageId, String turnId, ChatMessageType type, String content) {
        BotUserRecord user = botUserPersistenceService.findOrCreate(ilinkUserId);
        if (platformMessageId == null || platformMessageId.isBlank()) {
            return Optional.of(chatMessageRepository.insert(user.id(), null, MessageDirection.INBOUND, type, content, MessageStatus.RECEIVED, null));
        }
        return chatMessageRepository.insertInboundIfAbsent(user.id(), platformMessageId, turnId, type, content);
    }

    @Transactional
    public ChatMessageRecord saveOutboundText(String ilinkUserId, String content) {
        BotUserRecord user = botUserPersistenceService.findOrCreate(ilinkUserId);
        return chatMessageRepository.insert(
                user.id(),
                null,
                MessageDirection.OUTBOUND,
                ChatMessageType.TEXT,
                content,
                MessageStatus.SENT,
                null
        );
    }

    @Transactional
    public ChatMessageRecord saveFailedOutboundText(String ilinkUserId, String content, String errorMessage) {
        BotUserRecord user = botUserPersistenceService.findOrCreate(ilinkUserId);
        return chatMessageRepository.insert(
                user.id(),
                null,
                MessageDirection.OUTBOUND,
                ChatMessageType.TEXT,
                content,
                MessageStatus.FAILED,
                errorMessage
        );
    }

    @Transactional(readOnly = true)
    public Optional<ChatMessageRecord> findLatestOutboundText(String ilinkUserId) {
        return botUserPersistenceService.findByIlinkUserId(ilinkUserId)
                .flatMap(user -> chatMessageRepository.findLatestOutboundText(user.id()));
    }

    @Transactional(readOnly = true)
    public List<ChatMessageRecord> findRecentTextConversation(
            String ilinkUserId,
            String excludedExternalMessageId,
            int limit
    ) {
        if (ilinkUserId == null || ilinkUserId.isBlank() || limit <= 0) {
            return List.of();
        }
        return botUserPersistenceService.findByIlinkUserId(ilinkUserId)
                .map(user -> chatMessageRepository.findRecentTextConversation(
                        user.id(),
                        excludedExternalMessageId,
                        limit
                ))
                .orElseGet(List::of);
    }
}
