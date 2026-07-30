package com.example.ilinkbot.model.content.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

public record MediaBindRequest(
    @NotEmpty List<String> mediaUrls,
    List<String> imagePrompts
) {
    public MediaBindRequest {
        mediaUrls = mediaUrls == null ? List.of() : List.copyOf(mediaUrls);
        imagePrompts = imagePrompts == null ? List.of() : List.copyOf(imagePrompts);
    }
}
