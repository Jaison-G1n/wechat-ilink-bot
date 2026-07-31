package com.example.ilinkbot.model.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/** 图片生成完成后，将图片地址绑定到发布草稿。 */
public record DraftMediaBindRequest(
        @NotEmpty List<@NotBlank String> mediaUrls,
        List<String> imagePrompts
) {
    public DraftMediaBindRequest {
        mediaUrls = mediaUrls == null ? List.of() : List.copyOf(mediaUrls);
        imagePrompts = imagePrompts == null ? List.of() : List.copyOf(imagePrompts);
    }
}
