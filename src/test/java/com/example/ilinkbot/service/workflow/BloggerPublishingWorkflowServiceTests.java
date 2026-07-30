package com.example.ilinkbot.service.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

import com.example.ilinkbot.db.enums.PublishSessionStatus;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.DraftResult.DraftMediaItem;
import com.example.ilinkbot.model.publish.PublishDraftSnapshot;
import com.example.ilinkbot.model.publish.PublishSessionCreatedResponse;
import com.example.ilinkbot.model.publish.PublishSessionDraftResponse;
import com.example.ilinkbot.model.publish.PublishSessionStatusResponse;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.service.analytics.AnalyticsService;
import com.example.ilinkbot.service.publish.PublishSessionService;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class BloggerPublishingWorkflowServiceTests {

    private static final String USER_ID = "ilink-user";
    private static final long DRAFT_ID = 42L;

    private final PublishDraftService publishDraftService = mock();
    private final PublishSessionService publishSessionService = mock();
    private final AnalyticsService analyticsService = mock();
    private final BloggerPublishingWorkflowService service =
            new BloggerPublishingWorkflowService(publishDraftService, publishSessionService, analyticsService);

    @Test
    void createsSessionFromOwnedApprovedDraftAndPreservesMediaOrder() {
        DraftResult approved = draft("APPROVED", List.of(
                media(2L, "https://cdn.example/second.jpg", "second prompt", 1),
                media(1L, "https://cdn.example/cover.jpg", "cover prompt", 0)));
        PublishSessionCreatedResponse created =
                new PublishSessionCreatedResponse("token", OffsetDateTime.now().plusMinutes(20));
        when(publishDraftService.listDrafts(USER_ID, "APPROVED")).thenReturn(List.of(approved));
        when(publishDraftService.markReadyToFill(DRAFT_ID)).thenReturn(draft("READY_TO_FILL", approved.mediaItems()));
        when(publishDraftService.bindMedia(
                DRAFT_ID,
                List.of("https://cdn.example/cover.jpg", "https://cdn.example/second.jpg"),
                List.of("cover prompt", "second prompt")))
                .thenReturn(draft("WAITING_USER_PUBLISH", approved.mediaItems()));
        when(publishSessionService.create(org.mockito.ArgumentMatchers.eq(USER_ID),
                org.mockito.ArgumentMatchers.any(PublishDraftSnapshot.class))).thenReturn(created);

        PublishSessionCreatedResponse result = service.createPublishSession(USER_ID, DRAFT_ID);

        assertThat(result).isSameAs(created);
        ArgumentCaptor<PublishDraftSnapshot> snapshotCaptor = ArgumentCaptor.forClass(PublishDraftSnapshot.class);
        verify(publishSessionService).create(org.mockito.ArgumentMatchers.eq(USER_ID), snapshotCaptor.capture());
        PublishDraftSnapshot snapshot = snapshotCaptor.getValue();
        assertThat(snapshot.draftId()).isEqualTo("42");
        assertThat(snapshot.draftVersion()).isEqualTo(1);
        assertThat(snapshot.title()).isEqualTo("Title");
        assertThat(snapshot.content()).isEqualTo("Body");
        assertThat(snapshot.topics()).containsExactly("health", "recipe");
        assertThat(snapshot.mediaUrls()).containsExactly(
                "https://cdn.example/cover.jpg", "https://cdn.example/second.jpg");

        InOrder order = inOrder(publishDraftService, publishSessionService);
        order.verify(publishDraftService).markReadyToFill(DRAFT_ID);
        order.verify(publishDraftService).bindMedia(
                DRAFT_ID,
                List.of("https://cdn.example/cover.jpg", "https://cdn.example/second.jpg"),
                List.of("cover prompt", "second prompt"));
        order.verify(publishSessionService).create(
                org.mockito.ArgumentMatchers.eq(USER_ID), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsDraftThatIsNotOwnedAndApproved() {
        when(publishDraftService.listDrafts(USER_ID, "APPROVED")).thenReturn(List.of());

        assertThatThrownBy(() -> service.createPublishSession(USER_ID, DRAFT_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("PUBLISH_DRAFT_NOT_FOUND_OR_FORBIDDEN");

        verify(publishDraftService, never()).markReadyToFill(DRAFT_ID);
        verify(publishSessionService, never()).create(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsApprovedDraftWithoutMedia() {
        when(publishDraftService.listDrafts(USER_ID, "APPROVED"))
                .thenReturn(List.of(draft("APPROVED", List.of())));

        assertThatThrownBy(() -> service.createPublishSession(USER_ID, DRAFT_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("PUBLISH_DRAFT_MEDIA_REQUIRED");

        verify(publishDraftService, never()).markReadyToFill(DRAFT_ID);
        verify(publishSessionService, never()).create(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void repeatedCreateDoesNotCreateSecondSessionAfterDraftLeavesApprovedStatus() {
        DraftResult approved = draft("APPROVED", List.of(
                media(1L, "https://cdn.example/cover.jpg", "cover", 0)));
        when(publishDraftService.listDrafts(USER_ID, "APPROVED"))
                .thenReturn(List.of(approved), List.of());
        when(publishDraftService.markReadyToFill(DRAFT_ID))
                .thenReturn(draft("READY_TO_FILL", approved.mediaItems()));
        when(publishDraftService.bindMedia(
                DRAFT_ID, List.of("https://cdn.example/cover.jpg"), List.of("cover")))
                .thenReturn(draft("WAITING_USER_PUBLISH", approved.mediaItems()));
        when(publishSessionService.create(
                org.mockito.ArgumentMatchers.eq(USER_ID), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new PublishSessionCreatedResponse("token", OffsetDateTime.now().plusMinutes(20)));

        service.createPublishSession(USER_ID, DRAFT_ID);
        assertThatThrownBy(() -> service.createPublishSession(USER_ID, DRAFT_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("PUBLISH_DRAFT_NOT_FOUND_OR_FORBIDDEN");

        verify(publishSessionService).create(
                org.mockito.ArgumentMatchers.eq(USER_ID), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void confirmUpdatesSessionDraftAndAnalytics() {
        PublishSessionDraftResponse sessionDraft = sessionDraft("42");
        PublishSessionStatusResponse confirmed =
                new PublishSessionStatusResponse(PublishSessionStatus.CONFIRMED);
        when(publishSessionService.getDraft(USER_ID, "token")).thenReturn(sessionDraft);
        when(publishDraftService.listDrafts(USER_ID, "WAITING_USER_PUBLISH"))
                .thenReturn(List.of(draft("WAITING_USER_PUBLISH", List.of())));
        when(publishSessionService.confirm(USER_ID, "token", "https://xiaohongshu.com/post/1"))
                .thenReturn(confirmed);
        when(publishDraftService.markPublished(DRAFT_ID, "https://xiaohongshu.com/post/1"))
                .thenReturn(draft("PUBLISHED", List.of()));

        PublishSessionStatusResponse result = service.confirmPublish(
                USER_ID, "token", "https://xiaohongshu.com/post/1");

        assertThat(result).isSameAs(confirmed);
        InOrder order = inOrder(publishSessionService, publishDraftService);
        order.verify(publishSessionService).getDraft(USER_ID, "token");
        order.verify(publishDraftService).listDrafts(USER_ID, "WAITING_USER_PUBLISH");
        order.verify(publishSessionService).confirm(USER_ID, "token", "https://xiaohongshu.com/post/1");
        order.verify(publishDraftService).markPublished(DRAFT_ID, "https://xiaohongshu.com/post/1");
        verify(analyticsService).registerPublishedPost(
                eq(USER_ID), eq(DRAFT_ID), eq("https://xiaohongshu.com/post/1"), anyString());
    }

    @Test
    void confirmRejectsBlankOrNonHttpPostUrlBeforeChangingState() {
        assertThatThrownBy(() -> service.confirmPublish(USER_ID, "token", " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("POST_URL_REQUIRED");
        assertThatThrownBy(() -> service.confirmPublish(USER_ID, "token", "javascript:alert(1)"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("POST_URL_INVALID");

        verifyNoInteractions(publishSessionService, publishDraftService, analyticsService);
    }

    @Test
    void confirmDoesNotLeaveWorkflowCompleteWhenAnalyticsRegistrationFails() {
        when(publishSessionService.getDraft(USER_ID, "token")).thenReturn(sessionDraft("42"));
        when(publishDraftService.listDrafts(USER_ID, "WAITING_USER_PUBLISH"))
                .thenReturn(List.of(draft("WAITING_USER_PUBLISH", List.of())));
        when(publishSessionService.confirm(USER_ID, "token", "https://xiaohongshu.com/post/1"))
                .thenReturn(new PublishSessionStatusResponse(PublishSessionStatus.CONFIRMED));
        when(publishDraftService.markPublished(DRAFT_ID, "https://xiaohongshu.com/post/1"))
                .thenReturn(draft("PUBLISHED", List.of()));
        when(analyticsService.registerPublishedPost(
                eq(USER_ID), eq(DRAFT_ID), eq("https://xiaohongshu.com/post/1"), anyString()))
                .thenThrow(new IllegalStateException("ANALYTICS_WRITE_FAILED"));

        assertThatThrownBy(() -> service.confirmPublish(
                USER_ID, "token", "https://xiaohongshu.com/post/1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("ANALYTICS_WRITE_FAILED");
        verify(publishSessionService).confirm(USER_ID, "token", "https://xiaohongshu.com/post/1");
        verify(publishDraftService).markPublished(DRAFT_ID, "https://xiaohongshu.com/post/1");
        verify(analyticsService).registerPublishedPost(
                eq(USER_ID), eq(DRAFT_ID), eq("https://xiaohongshu.com/post/1"), anyString());
    }

    @Test
    void failureUpdatesSessionThenDraft() {
        PublishSessionStatusResponse failed =
                new PublishSessionStatusResponse(PublishSessionStatus.FAILED);
        when(publishSessionService.getDraft(USER_ID, "token")).thenReturn(sessionDraft("42"));
        when(publishDraftService.listDrafts(USER_ID, "WAITING_USER_PUBLISH"))
                .thenReturn(List.of(draft("WAITING_USER_PUBLISH", List.of())));
        when(publishSessionService.fail(USER_ID, "token", "PAGE_CHANGED", "selector missing"))
                .thenReturn(failed);
        when(publishDraftService.markPublishFailed(DRAFT_ID, "selector missing"))
                .thenReturn(draft("PUBLISH_FAILED", List.of()));

        PublishSessionStatusResponse result = service.reportPublishFailure(
                USER_ID, "token", "PAGE_CHANGED", "selector missing");

        assertThat(result).isSameAs(failed);
        InOrder order = inOrder(publishSessionService, publishDraftService);
        order.verify(publishSessionService).fail(USER_ID, "token", "PAGE_CHANGED", "selector missing");
        order.verify(publishDraftService).markPublishFailed(DRAFT_ID, "selector missing");
    }

    @Test
    void stopsBeforeSessionCreationWhenDraftTransitionFails() {
        DraftResult approved = draft("APPROVED", List.of(
                media(1L, "https://cdn.example/cover.jpg", "cover", 0)));
        when(publishDraftService.listDrafts(USER_ID, "APPROVED")).thenReturn(List.of(approved));
        when(publishDraftService.markReadyToFill(DRAFT_ID))
                .thenReturn(DraftResult.failure("INVALID_STATUS", "transition failed"));

        assertThatThrownBy(() -> service.createPublishSession(USER_ID, DRAFT_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("INVALID_STATUS: transition failed");

        verify(publishSessionService, never()).create(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
    }

    private DraftResult draft(String status, List<DraftMediaItem> mediaItems) {
        return DraftResult.success(
                DRAFT_ID,
                7L,
                "Title",
                "Body",
                List.of("health", "recipe"),
                "Cover",
                status,
                "XIAOHONGSHU",
                "",
                "",
                null,
                null,
                mediaItems,
                OffsetDateTime.now().minusMinutes(1).toString(),
                OffsetDateTime.now().toString());
    }

    private DraftMediaItem media(long id, String url, String prompt, int sortOrder) {
        return new DraftMediaItem(id, url, prompt, "IMAGE", sortOrder);
    }

    private PublishSessionDraftResponse sessionDraft(String draftId) {
        return new PublishSessionDraftResponse(
                draftId,
                1,
                "Title",
                "Body",
                List.of("health"),
                List.of("https://cdn.example/cover.jpg"),
                OffsetDateTime.now().plusMinutes(10));
    }
}
