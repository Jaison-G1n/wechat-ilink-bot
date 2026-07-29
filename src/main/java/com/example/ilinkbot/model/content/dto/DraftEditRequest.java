package com.example.ilinkbot.model.content.dto;

import java.util.List;

/** 编辑草稿请求 */
public record DraftEditRequest(
    String title,
    String body,
    List<String> topicTags,
    String coverCopy,
    List<String> imageUrls,
    List<Integer> mediaSortOrder
) {
    public DraftEditRequest {
        topicTags = topicTags == null ? List.of() : List.copyOf(topicTags);
        imageUrls = imageUrls == null ? List.of() : List.copyOf(imageUrls);
        mediaSortOrder = mediaSortOrder == null ? List.of() : List.copyOf(mediaSortOrder);
    }
}
