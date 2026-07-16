package com.example.ilinkbot.model.deepseek;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatRequest {

    private String model;

    private List<ChatMessage> messages;

    private Double temperature;
}
