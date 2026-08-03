package com.example.ilinkbot.tools;

import com.example.ilinkbot.model.date.DateResult;
import com.example.ilinkbot.service.date.DateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class DateTool {
    public static final String NAME = "resolve_date";
    private final DateService dateService;

    /**
     * 解析用户指定的相对日期、时分偏移、星期表达式或绝对日期。
     * 支持：今天、明天、现在几点/当前时间、3分钟后、1小时后、本周周五、下周一、2026-07-25、2026年7月25日。
     * 返回结果含 date（YYYY-MM-DD）和 time（HH:mm），时间必须来自本工具，禁止自行推算。
     */
    @Tool(name = NAME, description = "查询或计算完整日期时间。用户询问今天、明天、现在几点/当前时间、X分钟后、X小时后、本周/下周某天、指定年月日时必须调用，禁止自行推算时间。返回结果含 date（YYYY-MM-DD）和 time（HH:mm）。")
    public DateResult resolveDate(
            @ToolParam(description = "时间表达式，示例：今天、5分钟后、2小时后、下周一、2026-07-25")
            String expression) {
        DateResult result;
        try {
            result = dateService.resolve(expression);
        } catch (RuntimeException exception) {
            log.warn("Date tool execution failed exceptionType={}", exception.getClass().getSimpleName());
            log.debug("Date tool execution failure detail", exception);
            result = DateResult.failure(expression, "DATE_INTERNAL_ERROR", "date tool execution failed");
        }
        log.info("Spring AI date tool completed success={} errorCode={}", result.success(),
                StringUtils.hasText(result.errorCode()) ? result.errorCode() : "none");
        return result;
    }
}
