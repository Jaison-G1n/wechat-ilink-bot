package com.example.ilinkbot.service.workflow;

import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.DraftResult.DraftMediaItem;
import com.example.ilinkbot.model.content.enums.DraftStatus;
import com.example.ilinkbot.model.publish.PublishDraftSnapshot;
import com.example.ilinkbot.model.publish.PublishSessionCreatedResponse;
import com.example.ilinkbot.model.publish.PublishSessionDraftResponse;
import com.example.ilinkbot.model.publish.PublishSessionStatusResponse;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.service.analytics.AnalyticsService;
import com.example.ilinkbot.service.publish.PublishSessionService;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class BloggerPublishingWorkflowService {

    private static final int INITIAL_DRAFT_VERSION = 1;

    private final PublishDraftService publishDraftService;
    private final PublishSessionService publishSessionService;
    private final AnalyticsService analyticsService;

    @Transactional
    public PublishSessionCreatedResponse createPublishSession(String ilinkUserId, long draftId) {
        DraftResult draft = requireOwnedDraft(ilinkUserId, draftId, DraftStatus.APPROVED);
        List<DraftMediaItem> mediaItems = sortedMedia(draft);
        if (mediaItems.isEmpty()) {
            throw new IllegalArgumentException("PUBLISH_DRAFT_MEDIA_REQUIRED");
        }

        PublishDraftSnapshot snapshot = new PublishDraftSnapshot(
                Long.toString(draftId),
                INITIAL_DRAFT_VERSION,
                draft.title(),
                draft.body(),
                draft.topicTags(),
                mediaItems.stream().map(DraftMediaItem::mediaUrl).toList());

        requireSuccess(publishDraftService.markReadyToFill(draftId));
        requireSuccess(publishDraftService.bindMedia(
                draftId,
                snapshot.mediaUrls(),
                mediaItems.stream().map(DraftMediaItem::imagePrompt).toList()));

        PublishSessionCreatedResponse response = publishSessionService.create(ilinkUserId, snapshot);
        log.info("Blogger publish workflow session created draftId={} mediaCount={}",
                draftId, snapshot.mediaUrls().size());
        return response;
    }

    @Transactional
    public PublishSessionStatusResponse confirmPublish(String ilinkUserId, String token, String postUrl) {
        if (!StringUtils.hasText(postUrl)) {
            throw new IllegalArgumentException("POST_URL_REQUIRED");
        }
        String normalizedPostUrl = postUrl.trim();
        if (!normalizedPostUrl.startsWith("http://") && !normalizedPostUrl.startsWith("https://")) {
            throw new IllegalArgumentException("POST_URL_INVALID");
        }
        PublishSessionDraftResponse sessionDraft = publishSessionService.getDraft(ilinkUserId, token);
        long draftId = parseDraftId(sessionDraft.draftId());
        requireOwnedDraft(ilinkUserId, draftId, DraftStatus.WAITING_USER_PUBLISH);

        PublishSessionStatusResponse response = publishSessionService.confirm(ilinkUserId, token, normalizedPostUrl);
        requireSuccess(publishDraftService.markPublished(draftId, normalizedPostUrl));
        analyticsService.registerPublishedPost(
                ilinkUserId,
                draftId,
                normalizedPostUrl,
                java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).toString());
        log.info("Blogger publish workflow confirmed draftId={}", draftId);
        return response;
    }

    @Transactional
    public PublishSessionStatusResponse reportPublishFailure(
            String ilinkUserId, String token, String code, String message) {
        PublishSessionDraftResponse sessionDraft = publishSessionService.getDraft(ilinkUserId, token);
        long draftId = parseDraftId(sessionDraft.draftId());
        requireOwnedDraft(ilinkUserId, draftId, DraftStatus.WAITING_USER_PUBLISH);

        PublishSessionStatusResponse response = publishSessionService.fail(ilinkUserId, token, code, message);
        requireSuccess(publishDraftService.markPublishFailed(draftId, message));
        log.warn("Blogger publish workflow failed draftId={} code={}", draftId, code);
        return response;
    }

    private DraftResult requireOwnedDraft(String ilinkUserId, long draftId, DraftStatus expectedStatus) {
        if (!StringUtils.hasText(ilinkUserId)) {
            throw new IllegalArgumentException("trusted user context is required");
        }
        DraftResult draft = publishDraftService.listDrafts(ilinkUserId, expectedStatus.name()).stream()
                .filter(item -> item.success() && item.draftId() != null && item.draftId() == draftId)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("PUBLISH_DRAFT_NOT_FOUND_OR_FORBIDDEN"));
        return draft;
    }

    private List<DraftMediaItem> sortedMedia(DraftResult draft) {
        if (draft.mediaItems() == null) {
            return List.of();
        }
        return draft.mediaItems().stream()
                .filter(item -> StringUtils.hasText(item.mediaUrl()))
                .sorted(Comparator.comparingInt(DraftMediaItem::sortOrder))
                .toList();
    }

    private long parseDraftId(String draftId) {
        try {
            return Long.parseLong(draftId);
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("PUBLISH_SESSION_DRAFT_ID_INVALID", exception);
        }
    }

    private void requireSuccess(DraftResult result) {
        if (result == null || !result.success()) {
            String errorCode = result == null || !StringUtils.hasText(result.errorCode())
                    ? "PUBLISH_DRAFT_UPDATE_FAILED" : result.errorCode();
            String errorMessage = result == null || !StringUtils.hasText(result.errorMessage())
                    ? "publish draft update failed" : result.errorMessage();
            throw new IllegalStateException(errorCode + ": " + errorMessage);
        }
    }
}
