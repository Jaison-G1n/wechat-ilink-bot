package com.example.ilinkbot.model.multimodal;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ModelMessageContent {

    private String type;

    @JsonProperty("image_url")
    private ModelImageUrl imageUrl;

    @JsonProperty("input_audio")
    private ModelInputAudio inputAudio;

    private String text;

    public static ModelMessageContent image(String dataUrl) {
        return new ModelMessageContent("image_url", new ModelImageUrl(dataUrl), null, null);
    }

    public static ModelMessageContent audio(String dataUrl, String format) {
        return new ModelMessageContent("input_audio", null, new ModelInputAudio(dataUrl, format), null);
    }

    public static ModelMessageContent text(String text) {
        return new ModelMessageContent("text", null, null, text);
    }
}
