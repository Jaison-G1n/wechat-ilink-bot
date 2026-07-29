package com.example.ilinkbot.model.publish;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
public record ConfirmPublishRequest(@NotBlank @Pattern(regexp = "https?://.+") String postUrl) { }
