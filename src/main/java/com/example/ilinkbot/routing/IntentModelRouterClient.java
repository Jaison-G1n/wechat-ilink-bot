package com.example.ilinkbot.routing;

import com.example.ilinkbot.config.IntentModelProperties;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 基于 Spring AI 官方结构化输出的一次意图调用：关系判断 + Skill 分类 + actionCode + 参数 + 歧义。 */
@Component
@RequiredArgsConstructor
public class IntentModelRouterClient implements IntentModelClient {

    private final ChatClient intentChatClient;
    private final IntentModelProperties properties;

    @Override
    public IntentRouteResult classify(String promptText, List<String> candidateSkills) {
        if (!StringUtils.hasText(properties.getApiKey())) {
            return null;
        }
        return intentChatClient.prompt()
                .user(prompt(promptText, candidateSkills))
                .call()
                .entity(IntentRouteResult.class);
    }

    private String prompt(String text, List<String> candidateSkills) {
        return "判断用户最新消息属于哪种情况，只输出结构化字段。\n"
                + "候选 Skill：" + String.join(",", candidateSkills == null ? List.of() : candidateSkills) + "\n"
                + "用户消息：" + text + "\n"
                + "relation 取值：FIELD_ANSWER/CURRENT_TOPIC/READ_ONLY_INTERRUPT/NEW_TOPIC/MIXED/AMBIGUOUS；"
                + "skillCode 只能从候选里选，actionCode 必须属于该 Skill；"
                + "模型只做意图判断与参数抽取，不执行任何工具。";
    }
}
