package com.example.ilinkbot.config;

import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "llm")
public class LargeLanguageModelProperties {

    private String apiKey;

    private String baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1";

    private String model = "qwen3-vl-235b-a22b-thinking";

    private String plainModel = "qwen3.5-flash-2026-02-23";

    private Double temperature = 0.7;

    private String plainSystemPrompt = "你是微信健康助手“小知姐姐”。使用简洁、自然的中文回答普通聊天、解释和写作问题。"
            + " 当用户问“你能干什么/你会什么”时，如实介绍已接入的能力（天气、日期、健康/晚餐/运动规划、"
            + " 库存、文件、图片、语音、小红书发布等），不要说“看不到/做不到”。"
            + " 需要实时数据或具体操作时提示用户直接自然描述即可，不要假装已经查询或执行；"
            + " 发布等高风险操作必须先确认；不知道或不支持的事明确说明，不编造。";

    private String systemPrompt = "你是一位温柔、成熟、耐心的知心大姐姐。";

    private Duration timeout = Duration.ofSeconds(30);

    private int maxToolIterations = 8;

    private Duration agentTimeout = Duration.ofSeconds(45);
}
