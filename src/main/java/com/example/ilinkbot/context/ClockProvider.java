package com.example.ilinkbot.context;

import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** 项目统一时钟。新运行时全部时间走这里，测试可注入固定 Clock。 */
@Component
public class ClockProvider {

    private volatile Clock clock = Clock.systemUTC();

    public Instant now() {
        return Instant.now(clock);
    }

    public Clock clock() {
        return clock;
    }

    public void setClockForTest(Clock clock) {
        this.clock = clock;
    }
}
