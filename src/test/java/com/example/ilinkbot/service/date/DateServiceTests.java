package com.example.ilinkbot.service.date;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.model.date.DateResult;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class DateServiceTests {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-07-23T04:00:00Z"),
            ZoneId.of("Asia/Shanghai"));
    private final DateService service = new DateService(CLOCK);

    @Test
    void resolvesCommonRelativeDates() {
        assertDate("今天", "2026-07-23", "星期四");
        assertDate("明天", "2026-07-24", "星期五");
        assertDate("后天", "2026-07-25", "星期六");
        assertDate("昨天", "2026-07-22", "星期三");
        assertDate("前天", "2026-07-21", "星期二");
    }

    @Test
    void resolvesExplicitAndUpcomingWeekdays() {
        assertDate("本周一", "2026-07-20", "星期一");
        assertDate("下周一", "2026-07-27", "星期一");
        assertDate("上周日", "2026-07-19", "星期日");
        assertDate("周五", "2026-07-24", "星期五");
        assertDate("星期四", "2026-07-23", "星期四");
    }

    @Test
    void resolvesIsoAndChineseAbsoluteDates() {
        assertDate("2028-02-29", "2028-02-29", "星期二");
        assertDate("2026年7月25日", "2026-07-25", "星期六");
    }

    @Test
    void returnsStructuredFailureForBlankInvalidAndUnsupportedExpressions() {
        assertThat(service.resolve(" ").errorCode()).isEqualTo(DateService.INVALID_DATE_EXPRESSION);
        assertThat(service.resolve("2026-02-30").errorCode()).isEqualTo(DateService.UNSUPPORTED_DATE_EXPRESSION);
        assertThat(service.resolve("过几天").errorCode()).isEqualTo(DateService.UNSUPPORTED_DATE_EXPRESSION);
    }

    /** 断言表达式被解析为预期日期、星期和默认时区。 */
    private void assertDate(String expression, String date, String dayOfWeek) {
        DateResult result = service.resolve(expression);
        assertThat(result.success()).isTrue();
        assertThat(result.date()).isEqualTo(date);
        assertThat(result.dayOfWeek()).isEqualTo(dayOfWeek);
        assertThat(result.timezone()).isEqualTo("Asia/Shanghai");
    }
}
