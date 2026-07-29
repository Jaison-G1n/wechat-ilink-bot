package com.example.ilinkbot.model.publish;

import java.util.List;

/** Immutable approved-draft contract consumed by the publishing module. */
public record PublishDraftSnapshot(String draftId, int draftVersion, String title, String content,
                                   List<String> topics, List<String> mediaUrls) { }
