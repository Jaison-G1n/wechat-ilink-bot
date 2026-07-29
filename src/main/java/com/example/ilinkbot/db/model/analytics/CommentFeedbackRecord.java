package com.example.ilinkbot.db.model.analytics;

import java.time.OffsetDateTime;

 public record CommentFeedbackRecord(
     long id,
    long userId,
 
    long postId,
    String anonymousId,
    String content,
    String contentHash,
    String sentiment,
    String labelTagsJson,
    OffsetDateTime createdAt
) {}
