package com.example.ilinkbot.intent;

public record ImageGenerationIntent(String prompt, boolean explicitCommand, String size) {

    public ImageGenerationIntent(String prompt, boolean explicitCommand) {
        this(prompt, explicitCommand, null);
    }
}
