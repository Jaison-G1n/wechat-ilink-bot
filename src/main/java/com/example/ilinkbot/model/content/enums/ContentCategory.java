package com.example.ilinkbot.model.content.enums;

/** 内容分类枚举 */
public enum ContentCategory {
    DIARY("饮食日记"),
    RECIPE("菜谱分享"),
    WORKOUT("训练记录"),
    NUTRITION_TIPS("营养知识"),
    GROCERY_SHOPPING("采购分享"),
    MEAL_PREP("备餐教程"),
    MOTIVATION("激励内容"),
    Q_AND_A("问答互动"),
    LIFESTYLE("生活方式"),
    OTHER("其他");

    private final String description;

    ContentCategory(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
