package com.example.ilinkbot.service.date;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.model.date.DateResult;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class DateServiceTests {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private DateService serviceAt(String isoLocalDateTime) {
        LocalDateTime fixed = LocalDateTime.parse(isoLocalDateTime);
        Clock clock = Clock.fixed(fixed.atZone(ZONE).toInstant(), ZONE);
        return new DateService(clock);
    }

    @Test
    void currentTimeExpressionReturnsDateAndClockTime() {
        DateService service = serviceAt("2026-08-03T16:23:45");

        DateResult result = service.resolve("现在几点");

        assertThat(result.success()).isTrue();
        assertThat(result.date()).isEqualTo("2026-08-03");
        assertThat(result.time()).isEqualTo("16:23");
        assertThat(result.dayOfWeek()).isEqualTo("星期一");
    }

    @Test
    void currentTimeAliasesAreSupported() {
        DateService service = serviceAt("2026-08-03T09:05:00");

        assertThat(service.resolve("现在").time()).isEqualTo("09:05");
        assertThat(service.resolve("当前时间").time()).isEqualTo("09:05");
        assertThat(service.resolve("现在时间").time()).isEqualTo("09:05");
    }

    @Test
    void relativeMinuteExpressionIncludesTargetTime() {
        DateService service = serviceAt("2026-08-03T16:23:45");

        DateResult result = service.resolve("3分钟后");

        assertThat(result.date()).isEqualTo("2026-08-03");
        assertThat(result.time()).isEqualTo("16:26");
    }
}
