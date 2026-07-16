package com.example.ilinkbot.model.deepseek;

import java.util.List;
import lombok.Data;

@Data
public class ChatResponse {

    private List<Choice> choices;
}
