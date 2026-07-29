package com.example.ilinkbot.model.analytics.dto;

import jakarta.validation.constraints.NotBlank;

public record CommentRequest(
    @NotBlank String content,
    @NotBlank String commenterIdentity
) {}
