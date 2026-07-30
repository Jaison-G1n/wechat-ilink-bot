package com.example.ilinkbot.service.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.PublishDraftRecord;
import com.example.ilinkbot.db.model.content.PublishMediaRecord;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.db.repository.content.PublishDraftRepository;
import com.example.ilinkbot.db.repository.content.PublishMediaRepository;
import com.example.ilinkbot.exception.ContentException;
import com.example.ilinkbot.model.content.dto.DraftApproveRequest;
import com.example.ilinkbot.model.content.dto.DraftEditRequest;
import com.example.ilinkbot.model.content.dto.DraftRegenerateRequest;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

class PublishDraftServiceTests {

    private final BotUserResolver userResolver = mock();
    private final PublishDraftRepository publishDraftRepository = mock();
    private final PublishMediaRepository publishMediaRepository = mock();
    private final DailyContentPlanRepository dailyContentPlanRepository = mock();
    private final ContentValidationService validationService = mock();
    private final ChatClient chatClient = mock();
    private PublishDraftService service;

    private final OffsetDateTime now = OffsetDateTime.now();
    private final DailyContentPlanRecord dailyPlan = new DailyContentPlanRecord(10L, 1L, "2026-07-27",
            "减脂餐", "正文内容", "[\"健身\"]", "封面", "[]", "[]", "[]", "{}", "", "", "", "[]", "",
            null, "daily_key", "GENERATED", now, now, now, "[]");
    private final PublishDraftRecord draftRecord = new PublishDraftRecord(100L, 1L, 10L,
            "减脂餐", "正文内容", "[\"健身\"]", "封面", "GENERATING", "XIAOHONGSHU",
            "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);

    @BeforeEach
    void setUp() {
        service = new PublishDraftService(userResolver, publishDraftRepository,
                publishMediaRepository, dailyContentPlanRepository, validationService, chatClient);
    }

    @Test
    void createDraftRejectsMissingFields() {
        assertThat(service.createDraft(null, 1L, "key").success()).isFalse();
        assertThat(service.createDraft("u1", 1L, null).success()).isFalse();
        assertThat(service.createDraft("u1", 1L, "").success()).isFalse();
    }

    @Test
    void createDraftRejectsUnknownUser() {
        when(userResolver.requireDatabaseUserId("unknown")).thenThrow(
                new IllegalArgumentException("no user"));
        assertThatThrownBy(() -> service.createDraft("unknown", 1L, "key"))
                .isInstanceOf(ContentException.class);
    }

    @Test
    void createDraftReturnsExistingOnIdempotentCall() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(publishDraftRepository.findByUniqueKey(1L, "draft_key"))
                .thenReturn(Optional.of(draftRecord));
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of());

        DraftResult result = service.createDraft("u1", 10L, "draft_key");
        assertThat(result.success()).isTrue();
        assertThat(result.draftId()).isEqualTo(100L);
        verify(publishDraftRepository, never()).insert(anyLong(), any(), anyString(), anyString(),
                anyString(), anyString(), anyString());
    }

    @Test
    void createDraftThrowsWhenDailyPlanNotFound() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(dailyContentPlanRepository.findByIdAndUserId(999L, 1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createDraft("u1", 999L, "new_key"))
                .isInstanceOf(ContentException.class)
                .hasMessageContaining("daily content plan not found");
    }

    @Test
    void createDraftSucceeds() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(dailyContentPlanRepository.findByIdAndUserId(10L, 1L)).thenReturn(Optional.of(dailyPlan));
        when(publishDraftRepository.insert(1L, 10L, "减脂餐", "正文内容", "[\"健身\"]", "封面", "new_key"))
                .thenReturn(draftRecord);
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of());

        DraftResult result = service.createDraft("u1", 10L, "new_key");
        assertThat(result.success()).isTrue();
        assertThat(result.draftId()).isEqualTo(100L);
    }

    @Test
    void validationAndSubmitTransitionsToWaitingApproval() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(draftRecord));
        when(validationService.validateDraftStatusTransition(
                com.example.ilinkbot.model.content.enums.DraftStatus.GENERATING,
                com.example.ilinkbot.model.content.enums.DraftStatus.VALIDATING))
                .thenReturn(new com.example.ilinkbot.service.content.ContentValidationService.ValidationResult(true, null, null));
        when(validationService.validateDraft(100L)).thenReturn(List.of());
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of());
        var updatedDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "WAITING_APPROVAL", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(draftRecord), Optional.of(updatedDraft));

        DraftResult result = service.validateAndSubmit("u1", 100L);
        assertThat(result.status()).isEqualTo("WAITING_APPROVAL");
    }

    @Test
    void approveTransitionsToApproved() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var approvingDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "WAITING_APPROVAL", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(approvingDraft));
        when(validationService.validateDraftStatusTransition(
                com.example.ilinkbot.model.content.enums.DraftStatus.WAITING_APPROVAL,
                com.example.ilinkbot.model.content.enums.DraftStatus.APPROVED))
                .thenReturn(new com.example.ilinkbot.service.content.ContentValidationService.ValidationResult(true, null, null));
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of());
        var approvedDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "APPROVED", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(approvingDraft), Optional.of(approvedDraft));

        DraftResult result = service.approve("u1", 100L, new DraftApproveRequest(true, null));
        assertThat(result.status()).isEqualTo("APPROVED");
    }

    @Test
    void bindMediaRequiresReadyToFillStatus() {
        var draft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "GENERATING", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findById(100L)).thenReturn(Optional.of(draft));
        DraftResult result = service.bindMedia(100L, List.of("url1"), List.of("prompt1"));
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("INVALID_STATUS");
    }

    @Test
    void cancelPublishedDraftFails() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var publishedDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "PUBLISHED", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, "http://url", now, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(publishedDraft));
        DraftResult result = service.cancelDraft("u1", 100L);
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("INVALID_STATUS");
    }

    @Test
    void editDraftUpdatesFields() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(draftRecord));
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of());
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(draftRecord), Optional.of(draftRecord));

        DraftResult result = service.editDraft("u1", 100L, new DraftEditRequest(
                "新标题", "新正文", List.of("标签1"), "新封面", null, null));
        assertThat(result.success()).isTrue();
        verify(publishDraftRepository).updateContent(eq(100L), eq("新标题"), eq("新正文"),
                eq("[\"标签1\"]"), eq("新封面"));
    }

    @Test
    void publishUpdatesUrlAndStatus() {
        var readyDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "WAITING_USER_PUBLISH", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findById(100L)).thenReturn(Optional.of(readyDraft));
        when(validationService.validateDraftStatusTransition(
                com.example.ilinkbot.model.content.enums.DraftStatus.WAITING_USER_PUBLISH,
                com.example.ilinkbot.model.content.enums.DraftStatus.PUBLISHED))
                .thenReturn(new com.example.ilinkbot.service.content.ContentValidationService.ValidationResult(true, null, null));
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of());
        var publishedDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "PUBLISHED", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, "http://url", now, now, now);
        when(publishDraftRepository.findById(100L)).thenReturn(Optional.of(readyDraft), Optional.of(publishedDraft));

        DraftResult result = service.markPublished(100L, "http://url");
        assertThat(result.success()).isTrue();
        assertThat(result.status()).isEqualTo("PUBLISHED");
    }

    @Test
    void markPublishedRejectsEmptyUrl() {
        assertThat(service.markPublished(100L, null).success()).isFalse();
        assertThat(service.markPublished(100L, "").success()).isFalse();
    }

    @Test
    void listDraftsFiltersByStatus() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(publishDraftRepository.findByStatus(1L, "WAITING_APPROVAL")).thenReturn(List.of(draftRecord));
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of());

        List<DraftResult> results = service.listDrafts("u1", "WAITING_APPROVAL");
        assertThat(results).hasSize(1);
    }

    @Test
    void listDraftsReturnsAllWhenNoStatusFilter() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(publishDraftRepository.findByUserId(1L)).thenReturn(List.of(draftRecord));
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of());

        List<DraftResult> results = service.listDrafts("u1", null);
        assertThat(results).hasSize(1);
    }

    @Test
    void regenerateFieldThrowsForPublishedDraft() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var publishedDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "PUBLISHED", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(publishedDraft));

        DraftResult result = service.regenerateField("u1", 100L, new DraftRegenerateRequest(List.of("title"), null));
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("INVALID_STATUS");
    }

    @Test
    void regenerateFieldRejectsInvalidField() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var generatingDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "VALIDATION_FAILED", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(generatingDraft));

        DraftResult result = service.regenerateField("u1", 100L, new DraftRegenerateRequest(List.of("invalidField"), null));
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("INVALID_FIELD");
    }

    @Test
    void approveRejectedTransitionsToGenerating() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var approvingDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "WAITING_APPROVAL", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(approvingDraft));
        when(validationService.validateDraftStatusTransition(
                com.example.ilinkbot.model.content.enums.DraftStatus.WAITING_APPROVAL,
                com.example.ilinkbot.model.content.enums.DraftStatus.GENERATING))
                .thenReturn(new com.example.ilinkbot.service.content.ContentValidationService.ValidationResult(true, null, null));
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of());
        var rejectedDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "GENERATING", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(approvingDraft), Optional.of(rejectedDraft));

        DraftResult result = service.approve("u1", 100L, new DraftApproveRequest(false, "需要修改"));
        assertThat(result.status()).isEqualTo("GENERATING");
    }

    @Test
    void getDraftRequiresUserId() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(draftRecord));
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of());

        DraftResult result = service.getDraft("u1", 100L);
        assertThat(result.success()).isTrue();
        assertThat(result.draftId()).isEqualTo(100L);
    }

    @Test
    void getDraftForbiddenForOtherUser() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getDraft("u1", 100L))
                .isInstanceOf(ContentException.class)
                .hasMessageContaining("not found or access denied");
    }

    @Test
    void bindMediaWithUserAuthRejectsInvalidUrl() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var readyDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "APPROVED", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(readyDraft));

        DraftResult result = service.bindMediaWithUserAuth("u1", 100L,
                List.of("ftp://invalid"), List.of("prompt1"));
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("INVALID_MEDIA_URL");
    }

    @Test
    void bindMediaWithUserAuthRejectsPublishedDraft() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var publishedDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "PUBLISHED", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, "http://url", now, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(publishedDraft));

        DraftResult result = service.bindMediaWithUserAuth("u1", 100L,
                List.of("http://valid.url/image.jpg"), List.of("prompt1"));
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("INVALID_STATUS");
    }

    @Test
    void bindMediaWithUserAuthSucceeds() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var approvedDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "APPROVED", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(approvedDraft));
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of(
                new PublishMediaRecord(1L, 100L, "http://valid.url/image.jpg", "prompt1", "IMAGE", 0, now)));
        var updatedDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "APPROVED", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(approvedDraft), Optional.of(updatedDraft));

        DraftResult result = service.bindMediaWithUserAuth("u1", 100L,
                List.of("http://valid.url/image.jpg"), List.of("prompt1"));
        assertThat(result.success()).isTrue();
    }

    @Test
    void regenerateFieldRejectsVoiceScriptAndRiskWarnings() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        var generatingDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "VALIDATION_FAILED", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(generatingDraft));

        DraftResult result = service.regenerateField("u1", 100L,
                new DraftRegenerateRequest(List.of("voiceScript", "riskWarnings"), null));
        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("INVALID_FIELD");
    }

    @Test
    void submitDraftTransitionsToWaitingApproval() {
        when(userResolver.requireDatabaseUserId("u1")).thenReturn(1L);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(draftRecord));
        when(validationService.validateDraftStatusTransition(
                com.example.ilinkbot.model.content.enums.DraftStatus.GENERATING,
                com.example.ilinkbot.model.content.enums.DraftStatus.VALIDATING))
                .thenReturn(new com.example.ilinkbot.service.content.ContentValidationService.ValidationResult(true, null, null));
        when(validationService.validateDraft(100L)).thenReturn(List.of());
        when(publishMediaRepository.findByDraftId(100L)).thenReturn(List.of());
        var approvedDraft = new PublishDraftRecord(100L, 1L, 10L, "减脂餐", "正文内容",
                "[\"健身\"]", "封面", "WAITING_APPROVAL", "XIAOHONGSHU",
                "draft_key", "DAILY_CONTENT", "", null, null, null, now, now);
        when(publishDraftRepository.findByIdAndUserId(100L, 1L)).thenReturn(Optional.of(draftRecord), Optional.of(approvedDraft));

        DraftResult result = service.submitDraft("u1", 100L);
        assertThat(result.status()).isEqualTo("WAITING_APPROVAL");
    }
}
