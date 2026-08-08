package com.example.ilinkbot.routing;

import com.example.ilinkbot.skill.impl.XiaohongshuPublishSkill;
import com.example.ilinkbot.skill.impl.WeeklyPublishSkill;
import com.example.ilinkbot.skill.api.RiskLevel;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 高置信规则路由：多个 Skill + 只读旧能力委托；不确定返回 NONE。 */
@Component
public class RuleBasedSkillRouter {

    private static final Pattern PEOPLE = Pattern.compile("(\\d+|[一二两三四五六七八九十]+)\\s*(?:个)?人");
    private static final Pattern BUDGET = Pattern.compile("预算\\s*(\\d+(?:\\.\\d+)?)\\s*(?:元|块)?");
    private static final Pattern WEEK_START = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern PUBLISH_TIME = Pattern.compile("(\\d{1,2}[:：]\\d{2})");
    private static final Pattern DISTANCE = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*公里");
    private static final Pattern MINUTES = Pattern.compile("(\\d+)\\s*分钟");

    public RouteDecision classify(String text) {
        if (!StringUtils.hasText(text)) {
            return RouteDecision.none();
        }
        String value = text.trim();

        RouteDecision weekly = weeklyPublish(value);
        if (weekly != null) {
            return weekly;
        }

        RouteDecision xhs = xiaohongshuPublish(value);
        if (xhs != null) {
            return xhs;
        }

        RouteDecision xhsEdit = singleNoteEdit(value);
        if (xhsEdit != null) {
            return xhsEdit;
        }

        RouteDecision mixed = mixedDinnerAndReadOnly(value);
        if (mixed != null) {
            return mixed;
        }

        RouteDecision legacy = legacyReadOnly(value);
        if (legacy != null) {
            return legacy;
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

    /** 周计划发布：明确的周计划/七天菜单话术优先走 Skill；未命中的表达由 agent 工具兜底。 */
    private RouteDecision weeklyPublish(String text) {
        boolean weeklyWord = containsAny(text, "周计划", "一周", "本周", "下周", "这周", "七天",
                "下周菜单", "一周菜单");
        boolean menuWord = containsAny(text, "菜单", "菜谱");
        boolean publishWord = containsAny(text, "发布", "定时");
        boolean arrangeWord = containsAny(text, "安排", "生成", "准备", "帮我", "规划");
        boolean statusWord = containsAny(text, "状态", "进度");
        boolean adjustWord = containsAny(text, "调整", "改成", "换", "修改", "重来");
        boolean cancelWord = containsAny(text, "取消", "终止", "停止", "不要发");
        if (!((weeklyWord && (publishWord || arrangeWord || adjustWord || statusWord))
                || (menuWord && publishWord))) {
            return null;
        }
        if (cancelWord) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, WeeklyPublishSkill.CODE,
                    WeeklyPublishSkill.ACTION_CANCEL, Map.of(), 90, RiskLevel.WRITE, "WEEKLY_CANCEL");
        }
        if (statusWord) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, WeeklyPublishSkill.CODE,
                    WeeklyPublishSkill.ACTION_STATUS, Map.of(), 85, RiskLevel.READ, "WEEKLY_STATUS");
        }
        if (adjustWord && !containsAny(text, "生成", "安排", "发布", "准备")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, WeeklyPublishSkill.CODE,
                    WeeklyPublishSkill.ACTION_ADJUST, Map.of("adjustmentRequest", text), 85,
                    RiskLevel.GENERATE, "WEEKLY_ADJUST");
        }
        return RouteDecision.skill(RelationType.NEW_TOPIC, WeeklyPublishSkill.CODE,
                WeeklyPublishSkill.ACTION_PREPARE, weeklyParameters(text), 88,
                RiskLevel.GENERATE, "WEEKLY_PUBLISH");
    }

    private Map<String, Object> weeklyParameters(String text) {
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
        Matcher week = WEEK_START.matcher(text);
        if (week.find()) {
            parameters.put("weekStart", week.group(1));
        }
        Matcher time = PUBLISH_TIME.matcher(text);
        if (time.find()) {
            parameters.put("publishTime", time.group(1).replace('：', ':'));
        }
        return parameters;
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

    /** 单篇测试草稿：确认发布前的查看 / 手动修改 / AI 重新生成。 */
    private RouteDecision singleNoteEdit(String text) {
        if (containsAny(text, "看看草稿", "查看草稿", "看下草稿", "再看一眼", "查看笔记", "看看笔记")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, XiaohongshuPublishSkill.CODE,
                    XiaohongshuPublishSkill.ACTION_VIEW, Map.of(), 85, RiskLevel.READ, "XHS_VIEW");
        }
        if (containsAny(text, "重新生成标题", "重写标题", "重新写标题")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, XiaohongshuPublishSkill.CODE,
                    XiaohongshuPublishSkill.ACTION_REGENERATE_TITLE, Map.of(), 85,
                    RiskLevel.GENERATE, "XHS_REGENERATE_TITLE");
        }
        if (containsAny(text, "重新生成正文", "重写正文", "重新写正文")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, XiaohongshuPublishSkill.CODE,
                    XiaohongshuPublishSkill.ACTION_REGENERATE_BODY, Map.of(), 85,
                    RiskLevel.GENERATE, "XHS_REGENERATE_BODY");
        }
        if (containsAny(text, "重新生成话题", "重新生成标签", "重写话题")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, XiaohongshuPublishSkill.CODE,
                    XiaohongshuPublishSkill.ACTION_REGENERATE_TOPICS, Map.of(), 85,
                    RiskLevel.GENERATE, "XHS_REGENERATE_TOPICS");
        }
        if (containsAny(text, "改标题", "修改标题", "标题改成", "标题改为", "标题换成", "换个标题", "换标题")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, XiaohongshuPublishSkill.CODE,
                    XiaohongshuPublishSkill.ACTION_UPDATE_TITLE, Map.of(), 85,
                    RiskLevel.WRITE, "XHS_UPDATE_TITLE");
        }
        if (containsAny(text, "改正文", "修改正文", "正文改成", "正文改为", "正文换成")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, XiaohongshuPublishSkill.CODE,
                    XiaohongshuPublishSkill.ACTION_UPDATE_BODY, Map.of(), 85,
                    RiskLevel.WRITE, "XHS_UPDATE_BODY");
        }
        if (containsAny(text, "改话题", "修改话题", "话题改成", "话题改为", "话题换成", "改标签", "修改标签")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, XiaohongshuPublishSkill.CODE,
                    XiaohongshuPublishSkill.ACTION_UPDATE_TOPICS, Map.of(), 85,
                    RiskLevel.WRITE, "XHS_UPDATE_TOPICS");
        }
        return null;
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
        // 把刚生成的计划确认为今日运动目标（写计划 + PLANNED 账，供日总结计算完成率）。
        // 放在运动关键词门之前：“就用这个计划”本身不含“跑/练”等词，也必须能路由。
        if (containsAny(text, "就用这个计划", "用这个计划", "采纳这个计划", "采用这个计划",
                "确认这个计划", "确认计划", "保存这个计划", "把计划设为目标", "把这个计划设为目标",
                "计划设为目标", "设定今日运动目标", "设置今日运动目标", "定为今日目标")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "WORKOUT_PLANNING", "SAVE_DAILY_PLAN",
                    Map.of(), 85, RiskLevel.WRITE, "WORKOUT_SAVE_DAILY_PLAN");
        }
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
        boolean health = containsAny(text, "健康档案", "体重", "身高", "年龄", "性别", "岁", "健康目标", "减脂", "增肌", "维持",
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
        // 直接陈述身体信息（如“我身高175、体重70kg、男、21岁”）视为建档/更新：
        // 避免规则不命中后交给意图模型导致路由不稳定，或回退旧 Agent 被模型编造成“已更新”但未落库。
        if (containsProfileFields(text)) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "HEALTH_GOAL_PLANNING", "UPDATE_PROFILE",
                    Map.of(), 88, RiskLevel.WRITE, "HEALTH_PROFILE_STATEMENT");
        }
        if (containsAny(text, "目标", "减脂", "增肌", "维持")) {
            return RouteDecision.skill(RelationType.NEW_TOPIC, "HEALTH_GOAL_PLANNING", "SET_GOAL",
                    Map.of(), 80, RiskLevel.WRITE, "HEALTH_SET_GOAL");
        }
        return null;
    }

    /** 是否包含可解析的身体档案字段（身高/体重/年龄/性别/岁）且带有具体值（数字或男/女）。 */
    private boolean containsProfileFields(String text) {
        boolean field = containsAny(text, "身高", "体重", "年龄", "性别", "岁");
        if (!field) {
            return false;
        }
        return hasDigit(text) || containsAny(text, "男", "女");
    }

    private boolean hasDigit(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isDigit(text.charAt(i))) {
                return true;
            }
        }
        return false;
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
