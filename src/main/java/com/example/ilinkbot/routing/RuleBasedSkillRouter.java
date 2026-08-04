package com.example.ilinkbot.routing;

import com.example.ilinkbot.skill.impl.XiaohongshuPublishSkill;
import com.example.ilinkbot.skill.api.RiskLevel;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 高置信规则路由：三个 Skill + 只读旧能力委托；不确定返回 NONE。 */
@Component
public class RuleBasedSkillRouter {

    private static final Pattern PEOPLE = Pattern.compile("(\\d+|[一二两三四五六七八九十]+)\\s*(?:个)?人");
    private static final Pattern BUDGET = Pattern.compile("预算\\s*(\\d+(?:\\.\\d+)?)\\s*(?:元|块)?");
    private static final Pattern DISTANCE = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*公里");
    private static final Pattern MINUTES = Pattern.compile("(\\d+)\\s*分钟");

    public RouteDecision classify(String text) {
        if (!StringUtils.hasText(text)) {
            return RouteDecision.none();
        }
        String value = text.trim();
        if (isWeeklyPublishing(value)) {
            return RouteDecision.none();
        }

        RouteDecision xhs = xiaohongshuPublish(value);
        if (xhs != null) {
            return xhs;
        }

        RouteDecision mixed = mixedDinnerAndReadOnly(value);
        if (mixed != null) {
            return mixed;
        }

        RouteDecision legacy = legacyReadOnly(value);
        if (legacy != null) {
            return legacy;
        }

        RouteDecision content = content(value);
        if (content != null) {
            return content;
        }

        RouteDecision workout = workout(value);
        if (workout != null) {
            return workout;
        }

        RouteDecision health = healthGoal(value);
        if (health != null) {
            return health;
        }

        RouteDecision dinner = dinner(value);
        return dinner == null ? RouteDecision.none() : dinner;
    }

    /** 小红书发布意图：主题生成草稿，预览确认后发布。 */
    private RouteDecision xiaohongshuPublish(String text) {
        if (containsAny(text, "发布到小红书", "发到小红书", "发一篇小红书", "发一条小红书",
                "发布小红书", "发小红书", "把草稿发到小红书", "发笔记到小红书")
                || (containsAny(text, "小红书") && containsAny(text, "发布", "发一篇", "发一条", "发出去"))) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, XiaohongshuPublishSkill.CODE,
                    XiaohongshuPublishSkill.ACTION_PREPARE, Map.of(), 88,
                    RiskLevel.GENERATE, "XHS_PUBLISH");
        }
        return null;
    }

    /** 第二阶段新增 Skill 的明显表达。 */
    private RouteDecision content(String text) {
        if ((containsAny(text, "一周内容", "周内容", "一周选题", "下周饮食", "一周的健康内容", "一周的选题")
                || (text.contains("周") && containsAny(text, "内容", "选题")))
                && containsAny(text, "计划", "安排", "生成", "帮我")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WEEKLY_HEALTH_CONTENT",
                    "GENERATE_WEEKLY_PLAN", Map.of(), 88, RiskLevel.GENERATE, "WEEKLY_CONTENT");
        }
        if (containsAny(text, "根据周计划", "生成这一天的草稿", "生成小红书笔记", "写标题和正文", "生成草稿")
                || (text.contains("生成") && text.contains("笔记"))) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WEEKLY_HEALTH_CONTENT",
                    "CREATE_DRAFT_FROM_DAY_PLAN", Map.of(), 85, RiskLevel.GENERATE, "DRAFT_CREATE");
        }
        if (containsAny(text, "查看草稿")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WEEKLY_HEALTH_CONTENT",
                    "VIEW_DRAFT", Map.of(), 85, RiskLevel.READ, "DRAFT_VIEW");
        }
        if (containsAny(text, "修改标题")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WEEKLY_HEALTH_CONTENT",
                    "UPDATE_TITLE", Map.of(), 85, RiskLevel.WRITE, "DRAFT_UPDATE_TITLE");
        }
        if (containsAny(text, "改正文")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WEEKLY_HEALTH_CONTENT",
                    "UPDATE_BODY", Map.of(), 85, RiskLevel.WRITE, "DRAFT_UPDATE_BODY");
        }
        if (containsAny(text, "重新生成标题", "重写标题")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WEEKLY_HEALTH_CONTENT",
                    "REGENERATE_TITLE", Map.of(), 85, RiskLevel.GENERATE, "DRAFT_REGENERATE_TITLE");
        }
        if (containsAny(text, "重新生成正文")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WEEKLY_HEALTH_CONTENT",
                    "REGENERATE_BODY", Map.of(), 85, RiskLevel.GENERATE, "DRAFT_REGENERATE_BODY");
        }
        if (containsAny(text, "重新生成话题")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WEEKLY_HEALTH_CONTENT",
                    "REGENERATE_TOPICS", Map.of(), 85, RiskLevel.GENERATE, "DRAFT_REGENERATE_TOPICS");
        }
        if (containsAny(text, "批准草稿", "确认批准")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WEEKLY_HEALTH_CONTENT",
                    "APPROVE_DRAFT", Map.of(), 85, RiskLevel.WRITE, "DRAFT_APPROVE");
        }
        if (containsAny(text, "驳回草稿", "退回草稿")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WEEKLY_HEALTH_CONTENT",
                    "REJECT_DRAFT", Map.of(), 85, RiskLevel.WRITE, "DRAFT_REJECT");
        }
        return null;
    }

    private boolean isWeeklyPublishing(String text) {
        boolean publishing = containsAny(text, "发布", "定时");
        return publishing && containsAny(text, "一周", "本周", "周计划", "七天", "菜单", "菜谱", "确认发布");
    }

    private RouteDecision mixedDinnerAndReadOnly(String text) {
        if (!isDinnerRequest(text)) {
            return null;
        }
        if (containsAny(text, "天气", "下雨", "气温", "温度", "空气质量")) {
            return RouteDecision.legacy(RelationType.MIXED, LegacyIntentType.WEATHER_QUERY, 90,
                    dinnerParameters(text), "MIXED_DINNER_WEATHER");
        }
        return null;
    }

    private RouteDecision legacyReadOnly(String text) {
        if (containsAny(text, "天气", "下雨", "气温", "温度", "空气质量")) {
            return RouteDecision.legacy(RelationType.READ_ONLY_INTERRUPT, LegacyIntentType.WEATHER_QUERY, 90,
                    "WEATHER_KEYWORD");
        }
        if (containsAny(text, "今天几号", "现在几点", "当前时间", "星期几", "周几", "日期计算", "今天是")) {
            return RouteDecision.legacy(RelationType.READ_ONLY_INTERRUPT, LegacyIntentType.DATE_QUERY, 85,
                    "DATE_KEYWORD");
        }
        boolean pantryRead = (containsAny(text, "冰箱", "库存"))
                && (containsAny(text, "查看", "查询", "有什么", "还有多少", "还剩", "看看", "有多少"));
        if (pantryRead) {
            return RouteDecision.legacy(RelationType.READ_ONLY_INTERRUPT, LegacyIntentType.PANTRY_QUERY, 85,
                    "PANTRY_QUERY");
        }
        return null;
    }

    private RouteDecision dinner(String text) {
        if (!isDinnerRequest(text)) {
            return null;
        }
        if (containsAny(text, "采购清单", "缺什么", "采购缺口", "差什么", "需要买什么")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "DINNER_BUDGET_PLANNING",
                    "GENERATE_GROCERY_GAP", dinnerParameters(text), 90, RiskLevel.GENERATE, "DINNER_GROCERY_GAP");
        }
        Map<String, Object> parameters = dinnerParameters(text);
        String action = parameters.containsKey("budget") ? "PLAN_DINNER_WITH_BUDGET" : "PLAN_DINNER";
        return RouteDecision.skill(RelationType.NEW_TOPIC, "DINNER_BUDGET_PLANNING", action, parameters, 90,
                RiskLevel.GENERATE, "DINNER_KEYWORD");
    }

    private boolean isDinnerRequest(String text) {
        boolean meal = containsAny(text, "晚餐", "晚饭", "吃什么", "菜谱", "菜单", "做饭", "晚饭吃");
        boolean planning = containsAny(text, "安排", "规划", "计划", "帮我", "给我", "预算", "准备", "买菜", "采购");
        boolean workout = containsAny(text, "运动", "训练", "健身", "跑步", "游泳", "骑行");
        boolean budgetWithPeople = containsAny(text, "预算") && containsAny(text, "人", "吃饭");
        return (meal && planning || budgetWithPeople) && !workout;
    }

    private Map<String, Object> dinnerParameters(String text) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        Matcher people = PEOPLE.matcher(text);
        if (people.find()) {
            Integer count = people.group(1).matches("\\d+")
                    ? Integer.valueOf(people.group(1))
                    : ExpectedInputMatcher.chineseNumber(people.group(1));
            if (count != null) {
                parameters.put("peopleCount", count);
            }
        }
        Matcher budget = BUDGET.matcher(text);
        if (budget.find()) {
            parameters.put("budget", Double.valueOf(budget.group(1)));
        }
        return parameters;
    }

    private RouteDecision workout(String text) {
        boolean workout = containsAny(text, "训练", "健身", "运动", "跑步", "慢跑", "跑", "骑行", "游泳", "锻炼");
        if (!workout) {
            return null;
        }
        if (containsAny(text, "刚跑完", "跑完了", "练完了", "骑完了", "游完了", "完成", "记录运动", "记一下", "记录跑步")) {
            Map<String, Object> parameters = new LinkedHashMap<>();
            Matcher distance = DISTANCE.matcher(text);
            if (distance.find()) {
                parameters.put("distanceKm", Double.valueOf(distance.group(1)));
            }
            Matcher minutes = MINUTES.matcher(text);
            if (minutes.find()) {
                parameters.put("durationMinutes", Integer.valueOf(minutes.group(1)));
            }
            if (text.contains("跑")) {
                parameters.put("type", "RUNNING");
            } else if (text.contains("骑")) {
                parameters.put("type", "CYCLING");
            } else if (text.contains("游")) {
                parameters.put("type", "SWIMMING");
            } else {
                parameters.put("type", "WALKING");
            }
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WORKOUT_PLANNING", "RECORD_COMPLETION",
                    parameters, 95, RiskLevel.WRITE, "WORKOUT_COMPLETED");
        }
        if (containsAny(text, "查看计划", "看看计划", "查看训练计划", "我的计划")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WORKOUT_PLANNING", "VIEW_PLAN",
                    Map.of(), 80, RiskLevel.READ, "WORKOUT_VIEW_PLAN");
        }
        if (containsAny(text, "总结", "汇总", "查看运动记录", "运动记录", "本周运动")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WORKOUT_PLANNING", "VIEW_SUMMARY",
                    Map.of(), 80, RiskLevel.READ, "WORKOUT_SUMMARY");
        }
        if (containsAny(text, "安排", "计划", "准备", "帮我", "规划", "制定", "想", "需要")) {
            Map<String, Object> parameters = new LinkedHashMap<>();
            Matcher distance = DISTANCE.matcher(text);
            if (distance.find()) {
                parameters.put("distanceKm", Double.valueOf(distance.group(1)));
            }
            Matcher minutes = MINUTES.matcher(text);
            if (minutes.find()) {
                parameters.put("durationMinutes", Integer.valueOf(minutes.group(1)));
            }
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WORKOUT_PLANNING", "GENERATE_PLAN",
                    parameters, 85, RiskLevel.GENERATE, "WORKOUT_PLAN_KEYWORD");
        }
        return null;
    }

    private RouteDecision healthGoal(String text) {
        boolean health = containsAny(text, "健康档案", "体重", "身高", "健康目标", "减脂", "增肌", "维持",
                "基础代谢", "目标热量", "热量目标", "档案", "运动水平", "活动水平");
        if (!health) {
            return null;
        }
        if (containsAny(text, "查看", "查询", "显示", "看看我的", "我的档案")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "HEALTH_GOAL_PLANNING", "VIEW_PROFILE",
                    Map.of(), 90, RiskLevel.READ, "HEALTH_PROFILE_VIEW");
        }
        if (containsAny(text, "计算", "目标热量", "基础代谢", "热量目标", "吃多少")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "HEALTH_GOAL_PLANNING", "CALCULATE_TARGET",
                    Map.of(), 90, RiskLevel.READ, "HEALTH_CALCULATE_TARGET");
        }
        if (containsAny(text, "修改", "更新", "设置", "改成", "改为")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "HEALTH_GOAL_PLANNING", "UPDATE_PROFILE",
                    Map.of(), 85, RiskLevel.WRITE, "HEALTH_PROFILE_UPDATE");
        }
        if (containsAny(text, "目标", "减脂", "增肌", "维持")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "HEALTH_GOAL_PLANNING", "SET_GOAL",
                    Map.of(), 80, RiskLevel.WRITE, "HEALTH_SET_GOAL");
        }
        return null;
    }

    private boolean containsAny(String text, String... values) {
        for (String value : values) {
            if (text.contains(value)) {
                return true;
            }
        }
        return false;
    }
}
