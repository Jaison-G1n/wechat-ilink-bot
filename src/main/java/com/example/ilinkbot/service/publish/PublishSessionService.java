package com.example.ilinkbot.service.publish;

import com.example.ilinkbot.db.enums.PublishSessionStatus;
import com.example.ilinkbot.db.model.BotUserRecord;
import com.example.ilinkbot.db.model.PublishSessionRecord;
import com.example.ilinkbot.db.repository.PublishSessionRepository;
import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.model.publish.PublishDraftSnapshot;
import com.example.ilinkbot.model.publish.PublishSessionCreatedResponse;
import com.example.ilinkbot.model.publish.PublishSessionDraftResponse;
import com.example.ilinkbot.model.publish.PublishSessionStatusResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class PublishSessionService {
    private static final Duration SESSION_TTL = Duration.ofMinutes(20);
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private final PublishSessionRepository repository;
    private final BotUserPersistenceService botUserPersistenceService;
    private final PublishSessionTokenService tokenService;
    private final ObjectMapper objectMapper;

    @Transactional
    public PublishSessionCreatedResponse create(String ilinkUserId, PublishDraftSnapshot draft) {
        requireUserId(ilinkUserId); validateDraft(draft);
        BotUserRecord user = botUserPersistenceService.findOrCreate(ilinkUserId.trim());
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String token = tokenService.createToken();
        OffsetDateTime expiresAt = now.plus(SESSION_TTL);
        try {
            repository.insert(new PublishSessionRecord(UUID.randomUUID().toString(), user.id(), draft.draftId(),
                    draft.draftVersion(), draft.title().trim(), draft.content().trim(), writeList(draft.topics()),
                    writeList(draft.mediaUrls()), tokenService.hash(token), PublishSessionStatus.CREATED, expiresAt,
                    null, null, null, null, null, null, null));
        } catch (DataAccessException exception) {
            if (isActiveSessionConflict(exception)) {
                throw new IllegalStateException("PUBLISH_SESSION_ALREADY_ACTIVE", exception);
            }
            throw exception;
        }
        return new PublishSessionCreatedResponse(token, expiresAt);
    }

    @Transactional(readOnly = true)
    public PublishSessionDraftResponse getDraft(String ilinkUserId, String token) {
        PublishSessionRecord record = requireOwnedOpenSession(ilinkUserId, token);
        return new PublishSessionDraftResponse(record.draftId(), record.draftVersion(), record.title(), record.content(),
                readList(record.topicsJson()), readList(record.mediaUrlsJson()), record.expiresAt());
    }

    @Transactional
    public PublishSessionStatusResponse markStarted(String ilinkUserId, String token) {
        PublishSessionRecord record = requireOwnedOpenSession(ilinkUserId, token);
        if (!repository.markStarted(record.id(), OffsetDateTime.now(ZoneOffset.UTC))) throw new IllegalStateException("PUBLISH_SESSION_NOT_STARTABLE");
        return new PublishSessionStatusResponse(PublishSessionStatus.FILLING);
    }

    @Transactional
    public PublishSessionStatusResponse confirm(String ilinkUserId, String token, String postUrl) {
        PublishSessionRecord record = requireOwnedOpenSession(ilinkUserId, token);
        if (!repository.markConfirmed(record.id(), postUrl.trim(), OffsetDateTime.now(ZoneOffset.UTC))) throw new IllegalStateException("PUBLISH_SESSION_NOT_CONFIRMABLE");
        return new PublishSessionStatusResponse(PublishSessionStatus.CONFIRMED);
    }

    @Transactional
    public PublishSessionStatusResponse fail(String ilinkUserId, String token, String code, String message) {
        PublishSessionRecord record = requireOwnedOpenSession(ilinkUserId, token);
        if (!repository.markFailed(record.id(), code.trim(), message.trim(), OffsetDateTime.now(ZoneOffset.UTC))) throw new IllegalStateException("PUBLISH_SESSION_NOT_FAILABLE");
        return new PublishSessionStatusResponse(PublishSessionStatus.FAILED);
    }

    @Transactional public int expireSessions() { return repository.expireOpenSessions(OffsetDateTime.now(ZoneOffset.UTC)); }

    private PublishSessionRecord requireOwnedOpenSession(String ilinkUserId, String token) {
        requireUserId(ilinkUserId);
        if (!StringUtils.hasText(token)) throw new IllegalArgumentException("publish session token must not be blank");
        PublishSessionRecord record = repository.findByTokenHash(tokenService.hash(token.trim()))
                .orElseThrow(() -> new IllegalArgumentException("PUBLISH_SESSION_NOT_FOUND"));
        BotUserRecord user = botUserPersistenceService.findByIlinkUserId(ilinkUserId.trim())
                .orElseThrow(() -> new IllegalArgumentException("PUBLISH_SESSION_FORBIDDEN"));
        if (record.userId() != user.id()) throw new IllegalArgumentException("PUBLISH_SESSION_FORBIDDEN");
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (!record.expiresAt().isAfter(now)) { repository.expireOpenSessions(now); throw new IllegalStateException("PUBLISH_SESSION_EXPIRED"); }
        if (record.status() == PublishSessionStatus.CONFIRMED || record.status() == PublishSessionStatus.FAILED || record.status() == PublishSessionStatus.EXPIRED) throw new IllegalStateException("PUBLISH_SESSION_CLOSED");
        return record;
    }
    private void validateDraft(PublishDraftSnapshot draft) {
        if (draft == null || !StringUtils.hasText(draft.draftId()) || draft.draftVersion() < 1 || !StringUtils.hasText(draft.title()) || !StringUtils.hasText(draft.content()) || draft.mediaUrls() == null || draft.mediaUrls().isEmpty()) throw new IllegalArgumentException("approved draft snapshot is incomplete");
    }
    private boolean isActiveSessionConflict(DataAccessException exception) {
        String message = exception.toString().toLowerCase(Locale.ROOT);
        return message.contains("uq_publish_session_active_draft")
                || (message.contains("unique")
                && message.contains("publish_session.user_id")
                && message.contains("publish_session.draft_id")
                && message.contains("publish_session.draft_version"));
    }
    private void requireUserId(String value) { if (!StringUtils.hasText(value)) throw new IllegalArgumentException("trusted user context is required"); }
    private String writeList(List<String> values) { try { return objectMapper.writeValueAsString(values == null ? List.of() : values); } catch (JsonProcessingException e) { throw new IllegalStateException("PUBLISH_SESSION_SERIALIZATION_FAILED", e); } }
    private List<String> readList(String json) { try { return objectMapper.readValue(json, STRING_LIST); } catch (JsonProcessingException e) { throw new IllegalStateException("PUBLISH_SESSION_DESERIALIZATION_FAILED", e); } }
}
