package com.example.ilinkbot.controller.content;

import com.example.ilinkbot.model.common.ResultDTO;
import com.example.ilinkbot.model.content.dto.DailyContentRequestDTO;
import com.example.ilinkbot.model.content.dto.DailyContentResult;
import com.example.ilinkbot.model.content.dto.DraftApproveRequest;
import com.example.ilinkbot.model.content.dto.DraftEditRequest;
import com.example.ilinkbot.model.content.dto.DraftMediaBindRequest;
import com.example.ilinkbot.model.content.dto.DraftMediaGenerationResult;
import com.example.ilinkbot.model.content.dto.DraftRegenerateRequest;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.GeneratePlanRequestDTO;
import com.example.ilinkbot.model.content.dto.MediaBindRequest;
import com.example.ilinkbot.model.content.dto.WeeklyPlanResult;
import com.example.ilinkbot.service.content.DailyContentService;
import com.example.ilinkbot.service.content.DraftMediaGenerationService;
import com.example.ilinkbot.service.content.PublishDraftService;
import com.example.ilinkbot.service.content.WeeklyPlanningService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ContentController {

    private final WeeklyPlanningService weeklyPlanningService;
    private final DailyContentService dailyContentService;
    private final DraftMediaGenerationService draftMediaGenerationService;
    private final PublishDraftService publishDraftService;

    public ContentController(WeeklyPlanningService weeklyPlanningService,
            DailyContentService dailyContentService,
            DraftMediaGenerationService draftMediaGenerationService,
            PublishDraftService publishDraftService) {
        this.weeklyPlanningService = weeklyPlanningService;
        this.dailyContentService = dailyContentService;
        this.draftMediaGenerationService = draftMediaGenerationService;
        this.publishDraftService = publishDraftService;
    }

    @PostMapping("/weekly-plans/generate")
    public ResultDTO<WeeklyPlanResult> generateWeeklyPlan(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @Valid @RequestBody GeneratePlanRequestDTO request) {
        WeeklyPlanResult result = weeklyPlanningService.generateWeeklyPlan(
                request.toServiceRequest(ilinkUserId));
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "generate failed");
        }
        return ResultDTO.success(result);
    }

    @GetMapping("/weekly-plans/current")
    public ResultDTO<WeeklyPlanResult> getCurrentWeekPlan(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @RequestParam @NotBlank String weekStart) {
        WeeklyPlanResult result = weeklyPlanningService.getCurrentWeekPlan(ilinkUserId, weekStart);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "not found");
        }
        return ResultDTO.success(result);
    }

    @PostMapping("/daily-contents/generate")
    public ResultDTO<DailyContentResult> generateDailyContent(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @Valid @RequestBody DailyContentRequestDTO request) {
        DailyContentResult result = dailyContentService.generateDailyContent(
                request.toServiceRequest(ilinkUserId));
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "generate failed");
        }
        return ResultDTO.success(result);
    }

    // 修复点：新增 POST /api/daily-contents/{dailyContentPlanId}/draft 接口
    @PostMapping("/daily-contents/{dailyContentPlanId}/draft")
    public ResultDTO<DraftResult> createDraftFromDailyContent(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long dailyContentPlanId) {
        DraftResult result = dailyContentService.createDraftFromDailyContent(ilinkUserId, dailyContentPlanId);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "create draft failed");
        }
        return ResultDTO.success(result);
    }

    // 修复点：新增 POST /api/publish-drafts/{draftId}/submit 接口
    @PostMapping("/publish-drafts/{draftId}/submit")
    public ResultDTO<DraftResult> submitDraft(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long draftId) {
        DraftResult result = publishDraftService.submitDraft(ilinkUserId, draftId);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "submit failed");
        }
        return ResultDTO.success(result);
    }

    @GetMapping("/publish-drafts")
    public ResultDTO<List<DraftResult>> listDrafts(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @RequestParam(required = false) String status) {
        List<DraftResult> drafts = publishDraftService.listDrafts(ilinkUserId, status);
        return ResultDTO.success(drafts);
    }

    @GetMapping("/publish-drafts/{id}")
    public ResultDTO<DraftResult> getDraft(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long id) {
        // 修复点：传 userId 做用户归属校验
        DraftResult result = publishDraftService.getDraft(ilinkUserId, id);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "draft not found");
        }
        return ResultDTO.success(result);
    }

    /** 手动重试草稿图片生成；正常创建草稿后会自动排队。 */
    @PostMapping("/publish-drafts/{draftId}/generate-media")
    public ResultDTO<DraftMediaGenerationResult> generateDraftMedia(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long draftId) {
        DraftMediaGenerationResult result = draftMediaGenerationService.queue(ilinkUserId, draftId);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "media generation failed");
        }
        return ResultDTO.success(result);
    }

    /** 将图片生成服务返回的地址绑定到草稿，保留当前审核状态不变。 */
    @PostMapping("/publish-drafts/{id}/media")
    public ResultDTO<DraftResult> bindDraftMedia(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long id,
            @Valid @RequestBody DraftMediaBindRequest request) {
        DraftResult result = publishDraftService.bindDraftMedia(ilinkUserId, id, request);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "media bind failed");
        }
        return ResultDTO.success(result);
    }

    @PutMapping("/publish-drafts/{id}")
    public ResultDTO<DraftResult> editDraft(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long id,
            @Valid @RequestBody DraftEditRequest request) {
        // 修复点：传 userId 做用户归属校验
        DraftResult result = publishDraftService.editDraft(ilinkUserId, id, request);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "edit failed");
        }
        return ResultDTO.success(result);
    }

    @PostMapping("/publish-drafts/{id}/approve")
    public ResultDTO<DraftResult> approveDraft(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long id,
            @Valid @RequestBody DraftApproveRequest request) {
        // 修复点：传 userId 做用户归属校验
        DraftResult result = publishDraftService.approve(ilinkUserId, id, request);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "approve failed");
        }
        return ResultDTO.success(result);
    }

    @PostMapping("/publish-drafts/{id}/regenerate")
    public ResultDTO<DraftResult> regenerateDraft(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long id,
            @Valid @RequestBody DraftRegenerateRequest request) {
        // 修复点：传 userId 做用户归属校验，含真实 AI 重生成
        DraftResult result = publishDraftService.regenerateField(ilinkUserId, id, request);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "regenerate failed");
        }
        return ResultDTO.success(result);
    }

    @PostMapping("/publish-drafts/{id}/media")
    public ResultDTO<DraftResult> bindMedia(
            @RequestHeader("X-Bot-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long id,
            @Valid @RequestBody MediaBindRequest request) {
        DraftResult result = publishDraftService.bindMediaWithUserAuth(ilinkUserId, id,
                request.mediaUrls(), request.imagePrompts());
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "bind media failed");
        }
        return ResultDTO.success(result);
    }
}
