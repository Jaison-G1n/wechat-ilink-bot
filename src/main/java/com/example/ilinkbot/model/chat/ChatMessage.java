package com.example.ilinkbot.model.chat;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatMessage {

    private String role;

    private String content;

    public ChatMessage(String role, String content) {
        this.role = role;
        this.content = content;
    }
}
