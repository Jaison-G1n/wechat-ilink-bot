package com.example.ilinkbot.model.chat;

import java.util.List;
import lombok.Data;

@Data
public class ChatResponse {

    private String id;

    private List<Choice> choices;
}
