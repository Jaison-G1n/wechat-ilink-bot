package com.example.ilinkbot.service.content;

import com.example.ilinkbot.model.content.dto.WeeklyContentPlan;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Component;

/** 基于 Spring AI 结构化输出的周内容计划生成；调用失败返回 null，由 Skill 做修复与指纹限制。 */
@Component
public class StructuredWeeklyPlanGenerator implements WeeklyPlanGenerator {

    private final ChatClient chatClient;

    public StructuredWeeklyPlanGenerator(ChatModel chatModel) {
        this.chatClient = ChatClient.builder(chatModel).build();
    }

    @Override
    public WeeklyContentPlan generate(WeeklyContentInput input) {
        String prompt = "生成一周健康内容计划，必须输出结构化字段：\n"
                + "weekStart=" + input.weekStart() + "\n"
                + "goal=" + input.goal() + "\n"
                + "workoutDays=" + input.workoutDays() + "\n"
                + "excludedTopics=" + input.excludedTopics() + "\n"
                + "dailyPlans 必须恰好 7 项，date 从 weekStart 开始连续 7 天；contentType 只能取 NOTE 或 VIDEO；"
                + "这是规划，不是实际记录，不得把未来写成已完成。";
        try {
            return chatClient.prompt().user(prompt).call().entity(WeeklyContentPlan.class);
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
