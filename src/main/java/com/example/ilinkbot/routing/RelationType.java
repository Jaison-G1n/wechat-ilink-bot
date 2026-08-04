package com.example.ilinkbot.routing;

/** 当前消息与正在进行的任务的关系。 */
public enum RelationType {
    FIELD_ANSWER,
    CURRENT_TOPIC,
    READ_ONLY_INTERRUPT,
    NEW_TOPIC,
    MIXED,
    AMBIGUOUS
}
