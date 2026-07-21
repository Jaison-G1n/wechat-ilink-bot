package com.example.ilinkbot.model.multimodal;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ModelChatRequest {

    private String model;

    private List<ModelMessage> messages;

    private List<String> modalities;

    private boolean stream;

    @JsonProperty("stream_options")
    private ModelStreamOptions streamOptions;
}
