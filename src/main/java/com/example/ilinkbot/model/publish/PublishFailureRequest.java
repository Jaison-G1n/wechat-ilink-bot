package com.example.ilinkbot.model.publish;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
public record PublishFailureRequest(@NotBlank @Size(max = 64) String code,
                                    @NotBlank @Size(max = 500) String message) { }
