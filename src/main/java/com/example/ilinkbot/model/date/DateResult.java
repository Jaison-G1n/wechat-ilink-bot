package com.example.ilinkbot.model.date;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 日期工具返回给大模型的结构化结果，不包含聊天话术。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DateResult(boolean success, String expression, String date, String time,
                         String dayOfWeek, String timezone, String errorCode, String errorMessage) {

    /** 创建日期解析成功的结果。 */
    public static DateResult success(String expression, String date, String time,
            String dayOfWeek, String timezone) {
        return new DateResult(true, expression, date, time, dayOfWeek, timezone, null, null);
    }

    /** 创建日期解析失败的结构化结果。 */
    public static DateResult failure(String expression, String errorCode, String errorMessage) {
        return new DateResult(false, expression, null, null, null, null, errorCode, errorMessage);
    }
}
