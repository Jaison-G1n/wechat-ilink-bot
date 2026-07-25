package com.example.ilinkbot.service.health;

import com.example.ilinkbot.service.chat.AgentChatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class HealthOrchestrationHandler {

    private final AgentChatService agentChatService;

    public String handle(String userId, String text, String inboundMessageId) {
        String prompt = ORCHESTRATION_PROMPT + text;
        return agentChatService.chat(userId, prompt, inboundMessageId);
    }

    private static final String ORCHESTRATION_PROMPT =
            "【系统指令-健康编排】\n" +
                    "用户请求同时涉及运动和饮食的规划。请严格按照以下步骤调用工具来完成：\n" +
                    "\n" +
                    "第一步：调用 get_user_health_profile 获取用户健康档案。\n" +
                    "  如果缺少年龄、身高、体重等数据，直接向用户列出缺少的信息，不要猜测。\n" +
                    "\n" +
                    "第二步：调用 get_pantry_items 获取冰箱库存。\n" +
                    "\n" +
                    "第三步：调用 calculate_daily_energy_intake，\n" +
                    "  传入第一步获取的健康数据（性别、年龄、身高、体重、活动水平、目标），\n" +
                    "  获取每日参考摄入热量。如果缺少参数，向用户列出。\n" +
                    "\n" +
                    "第四步：调用 calculate_daily_energy_out，\n" +
                    "  传入第一步获取的健康数据和用户指定的运动时长（如果有），\n" +
                    "  获取运动消耗目标。\n" +
                    "\n" +
                    "第五步：调用 generate_workout_plan，\n" +
                    "  传入第四步的运动消耗目标和运动时长，生成运动方案。\n" +
                    "\n" +
                    "第六步：调用 generate_recipe 生成菜谱，\n" +
                    "  结合第二步的库存和第三步的热量目标设计菜单。\n" +
                    "\n" +
                    "第七步：调用 calculate_meal_nutrition 计算菜谱实际热量。\n" +
                    "\n" +
                    "第八步：调用 generate_shopping_list 和 estimate_grocery_cost，\n" +
                    "  生成采购清单并检查是否超预算。如果超预算，请重新调整菜谱，最多三次。\n" +
                    "\n" +
                    "最后综合所有结果生成包含运动和饮食的完整回复。\n" +
                    "\n" +
                    "用户原始请求：\n";
}