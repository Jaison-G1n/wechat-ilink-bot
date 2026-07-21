package com.example.ilinkbot.model.multimodal;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ModelStreamOptions {

    @JsonProperty("include_usage")
    private boolean includeUsage;
}
