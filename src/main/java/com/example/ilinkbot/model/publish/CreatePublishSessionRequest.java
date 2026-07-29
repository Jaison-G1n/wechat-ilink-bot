package com.example.ilinkbot.model.publish;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/** Temporary adapter until the publish-draft module supplies snapshots directly. */
public record CreatePublishSessionRequest(@NotBlank String draftId, @Min(1) int draftVersion,
        @NotBlank String title, @NotBlank String content, List<String> topics,
        @NotEmpty List<@NotBlank String> mediaUrls) {
    public PublishDraftSnapshot toSnapshot() {
        return new PublishDraftSnapshot(draftId, draftVersion, title, content,
                topics == null ? List.of() : List.copyOf(topics), List.copyOf(mediaUrls));
    }
}
