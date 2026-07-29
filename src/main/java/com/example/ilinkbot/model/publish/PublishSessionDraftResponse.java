package com.example.ilinkbot.model.publish;
import java.time.OffsetDateTime;
import java.util.List;
public record PublishSessionDraftResponse(String draftId, int draftVersion, String title, String content,
        List<String> topics, List<String> mediaUrls, OffsetDateTime expiresAt) { }
