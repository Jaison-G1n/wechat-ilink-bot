package com.example.ilinkbot.controller.content;

import com.example.ilinkbot.model.common.ResultDTO;
import com.example.ilinkbot.model.content.dto.DailyContentRequestDTO;
import com.example.ilinkbot.model.content.dto.DailyContentResult;
import com.example.ilinkbot.model.content.dto.DraftApproveRequest;
import com.example.ilinkbot.model.content.dto.DraftEditRequest;
import com.example.ilinkbot.model.content.dto.DraftRegenerateRequest;
import com.example.ilinkbot.model.content.dto.DraftResult;
import com.example.ilinkbot.model.content.dto.GeneratePlanRequestDTO;
import com.example.ilinkbot.model.content.dto.WeeklyPlanResult;
import com.example.ilinkbot.service.content.DailyContentService;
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
    private final PublishDraftService publishDraftService;

    public ContentController(WeeklyPlanningService weeklyPlanningService,
            DailyContentService dailyContentService,
            PublishDraftService publishDraftService) {
        this.weeklyPlanningService = weeklyPlanningService;
        this.dailyContentService = dailyContentService;
        this.publishDraftService = publishDraftService;
    }

    @PostMapping("/weekly-plans/generate")
    public ResultDTO<WeeklyPlanResult> generateWeeklyPlan(
            @RequestHeader("X-Ilink-User-Id") @NotBlank String ilinkUserId,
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
            @RequestHeader("X-Ilink-User-Id") @NotBlank String ilinkUserId,
            @RequestParam @NotBlank String weekStart) {
        WeeklyPlanResult result = weeklyPlanningService.getCurrentWeekPlan(ilinkUserId, weekStart);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "not found");
        }
        return ResultDTO.success(result);
    }

    @PostMapping("/daily-contents/generate")
    public ResultDTO<DailyContentResult> generateDailyContent(
            @RequestHeader("X-Ilink-User-Id") @NotBlank String ilinkUserId,
            @Valid @RequestBody DailyContentRequestDTO request) {
        DailyContentResult result = dailyContentService.generateDailyContent(
                request.toServiceRequest(ilinkUserId));
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "generate failed");
        }
        return ResultDTO.success(result);
    }

    @GetMapping("/publish-drafts")
    public ResultDTO<List<DraftResult>> listDrafts(
            @RequestHeader("X-Ilink-User-Id") @NotBlank String ilinkUserId,
            @RequestParam(required = false) String status) {
        List<DraftResult> drafts = publishDraftService.listDrafts(ilinkUserId, status);
        return ResultDTO.success(drafts);
    }

    @GetMapping("/publish-drafts/{id}")
    public ResultDTO<DraftResult> getDraft(
            @RequestHeader("X-Ilink-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long id) {
        DraftResult result = publishDraftService.getDraft(id);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "draft not found");
        }
        return ResultDTO.success(result);
    }

    @PutMapping("/publish-drafts/{id}")
    public ResultDTO<DraftResult> editDraft(
            @RequestHeader("X-Ilink-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long id,
            @Valid @RequestBody DraftEditRequest request) {
        DraftResult result = publishDraftService.editDraft(id, request);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "edit failed");
        }
        return ResultDTO.success(result);
    }

    @PostMapping("/publish-drafts/{id}/approve")
    public ResultDTO<DraftResult> approveDraft(
            @RequestHeader("X-Ilink-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long id,
            @Valid @RequestBody DraftApproveRequest request) {
        DraftResult result = publishDraftService.approve(id, request);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "approve failed");
        }
        return ResultDTO.success(result);
    }

    @PostMapping("/publish-drafts/{id}/regenerate")
    public ResultDTO<DraftResult> regenerateDraft(
            @RequestHeader("X-Ilink-User-Id") @NotBlank String ilinkUserId,
            @PathVariable long id,
            @Valid @RequestBody DraftRegenerateRequest request) {
        DraftResult result = publishDraftService.regenerateField(id, request);
        if (!result.success()) {
            return ResultDTO.failure(result.errorMessage() != null ? result.errorMessage() : "regenerate failed");
        }
        return ResultDTO.success(result);
    }
}
