package com.example.ilinkbot.controller.analytics;

import com.example.ilinkbot.model.analytics.dto.CommentRequest;
import com.example.ilinkbot.model.analytics.dto.MetricsRequest;
import com.example.ilinkbot.model.common.ResultDTO;
import com.example.ilinkbot.service.analytics.AnalyticsService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AnalyticsController {

    private static final String USER_HEADER = "X-Ilink-User-Id";

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @PostMapping("/social-posts/{postId}/metrics")
    public ResultDTO<?> saveMetrics(
            @RequestHeader(USER_HEADER) @NotBlank String ilinkUserId,
            @PathVariable long postId,
            @Valid @RequestBody MetricsRequest request) {
        try {
            var result = analyticsService.saveMetricsSnapshot(ilinkUserId, postId,
                    request.viewCount(), request.likeCount(), request.collectCount(),
                    request.commentCount(), request.shareCount(), request.followerGrowth());
            return ResultDTO.success(result);
        } catch (IllegalArgumentException e) {
            return ResultDTO.failure(e.getMessage());
        }
    }

    @PostMapping("/social-posts/{postId}/comments")
    public ResultDTO<?> saveComment(
            @RequestHeader(USER_HEADER) @NotBlank String ilinkUserId,
            @PathVariable long postId,
            @Valid @RequestBody CommentRequest request) {
        try {
            var result = analyticsService.saveComment(ilinkUserId, postId,
                    request.content(), request.commenterIdentity());
            return ResultDTO.success(result);
        } catch (IllegalArgumentException e) {
            return ResultDTO.failure(e.getMessage());
        }
    }

    @PostMapping("/social-posts/{postId}/review")
    public ResultDTO<?> generateReview(
            @RequestHeader(USER_HEADER) @NotBlank String ilinkUserId,
            @PathVariable long postId) {
        try {
            var result = analyticsService.generateSinglePostReview(ilinkUserId, postId);
            return ResultDTO.success(result);
        } catch (IllegalArgumentException e) {
            return ResultDTO.failure(e.getMessage());
        }
    }

    @GetMapping("/content-strategies/current")
    public ResultDTO<?> getCurrentStrategy(
            @RequestHeader(USER_HEADER) @NotBlank String ilinkUserId) {
        try {
            var result = analyticsService.getCurrentStrategy(ilinkUserId);
            return ResultDTO.success(result);
        } catch (IllegalArgumentException e) {
            return ResultDTO.failure(e.getMessage());
        }
    }

    @PostMapping("/content-strategies/{strategyId}/approve")
    public ResultDTO<?> approveStrategy(
            @RequestHeader(USER_HEADER) @NotBlank String ilinkUserId,
            @PathVariable long strategyId) {
        try {
            var result = analyticsService.approveStrategy(ilinkUserId, strategyId);
            return ResultDTO.success(result);
        } catch (IllegalArgumentException e) {
            return ResultDTO.failure(e.getMessage());
        }
    }
}
