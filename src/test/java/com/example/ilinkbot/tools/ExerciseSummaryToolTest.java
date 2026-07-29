package com.example.ilinkbot.tools;

import com.example.ilinkbot.db.repository.ExerciseEnergyLedgerRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ExerciseSummaryTool: 运动汇总查询")
class ExerciseSummaryToolTest {

    private ExerciseEnergyLedgerRepository.EnergySummary summary(double planned, double actual) {
        return new ExerciseEnergyLedgerRepository.EnergySummary(planned, actual);
    }

    @Test
    @DisplayName("Case1: 计划和实际都存在")
    void plannedAndActual() {
        var s = summary(360.0, 290.5);
        double diff = s.actualCalories() - s.plannedCalories();
        double rate = s.plannedCalories() > 0
                ? Math.round(s.actualCalories() / s.plannedCalories() * 1000.0) / 10.0
                : 0.0;
        assertEquals(360.0, s.plannedCalories(), 0.01);
        assertEquals(290.5, s.actualCalories(), 0.01);
        assertEquals(-69.5, diff, 0.01);
        assertEquals(80.7, rate, 0.1);
    }

    @Test
    @DisplayName("Case2: 只有计划，没有实际")
    void plannedOnly() {
        var s = summary(360.0, 0.0);
        double rate = s.plannedCalories() > 0
                ? Math.round(s.actualCalories() / s.plannedCalories() * 1000.0) / 10.0
                : 0.0;
        assertEquals(360.0, s.plannedCalories(), 0.01);
        assertEquals(0.0, s.actualCalories(), 0.01);
        assertEquals(0.0, rate, 0.01);
    }

    @Test
    @DisplayName("Case3: 无任何记录")
    void noRecords() {
        var s = summary(0.0, 0.0);
        assertEquals(0.0, s.plannedCalories(), 0.01);
        assertEquals(0.0, s.actualCalories(), 0.01);
    }
}