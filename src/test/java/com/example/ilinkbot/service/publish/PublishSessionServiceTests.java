package com.example.ilinkbot.service.publish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.enums.BotUserStatus;
import com.example.ilinkbot.db.model.BotUserRecord;
import com.example.ilinkbot.db.model.PublishSessionRecord;
import com.example.ilinkbot.db.repository.PublishSessionRepository;
import com.example.ilinkbot.db.service.BotUserPersistenceService;
import com.example.ilinkbot.model.publish.PublishDraftSnapshot;
import com.example.ilinkbot.model.publish.PublishSessionCreatedResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

class PublishSessionServiceTests {

    private final PublishSessionRepository repository = mock();
    private final BotUserPersistenceService botUserPersistenceService = mock();
    private final PublishSessionTokenService tokenService = mock();
    private final PublishSessionService service = new PublishSessionService(
            repository, botUserPersistenceService, tokenService, new ObjectMapper());

    @Test
    void createsSessionWithOpaqueTokenForDraftVersion() {
        when(botUserPersistenceService.findOrCreate("ilink-user")).thenReturn(user());
        when(tokenService.createToken()).thenReturn("new-token");
        when(tokenService.hash("new-token")).thenReturn("token-hash");
        when(repository.insert(any(PublishSessionRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        PublishSessionCreatedResponse response = service.create(" ilink-user ", draft());

        assertThat(response.token()).isEqualTo("new-token");
        assertThat(response.expiresAt()).isAfter(OffsetDateTime.now());
        ArgumentCaptor<PublishSessionRecord> record = ArgumentCaptor.forClass(PublishSessionRecord.class);
        verify(repository).insert(record.capture());
        assertThat(record.getValue().draftId()).isEqualTo("42");
        assertThat(record.getValue().draftVersion()).isEqualTo(3);
        assertThat(record.getValue().tokenHash()).isEqualTo("token-hash");
    }

    @Test
    void convertsActiveSessionUniqueConflictToStableBusinessError() {
        when(botUserPersistenceService.findOrCreate("ilink-user")).thenReturn(user());
        when(tokenService.createToken()).thenReturn("new-token");
        when(tokenService.hash("new-token")).thenReturn("token-hash");
        when(repository.insert(any(PublishSessionRecord.class))).thenThrow(
                new DuplicateKeyException("UNIQUE constraint failed: publish_session.user_id, "
                        + "publish_session.draft_id, publish_session.draft_version"));

        assertThatThrownBy(() -> service.create("ilink-user", draft()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("PUBLISH_SESSION_ALREADY_ACTIVE");
    }

    @Test
    void rejectsIncompleteDraftBeforeClosingOrInsertingAnySession() {
        PublishDraftSnapshot incomplete = new PublishDraftSnapshot("42", 1, "Title", "", List.of(), List.of());

        assertThatThrownBy(() -> service.create("ilink-user", incomplete))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("approved draft snapshot is incomplete");

        verify(repository, never()).insert(any(PublishSessionRecord.class));
    }

    private BotUserRecord user() {
        return new BotUserRecord(7L, "ilink-user", null, BotUserStatus.ACTIVE,
                null, null, null, null, null);
    }

    private PublishDraftSnapshot draft() {
        return new PublishDraftSnapshot("42", 3, "Title", "Body",
                List.of("health"), List.of("https://cdn.example/cover.jpg"));
    }
}
