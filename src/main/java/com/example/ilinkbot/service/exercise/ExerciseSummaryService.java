package com.example.ilinkbot.service.exercise;

import com.example.ilinkbot.db.repository.ExerciseEnergyLedgerRepository;
import com.example.ilinkbot.model.exercise.ExerciseSummaryResult;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ExerciseSummaryService {

    private final ExerciseEnergyLedgerRepository ledgerRepository;

    public ExerciseSummaryResult getDailySummary(long userId, LocalDate date) {
        var summary = ledgerRepository.sumByUserIdAndDate(userId, date.toString());
        double planned = summary.plannedCalories();
        double actual = summary.actualCalories();
        double difference = Math.round((actual - planned) * 10.0) / 10.0;
        double rate = planned > 0 ? Math.round(actual / planned * 1000.0) / 10.0 : 0.0;
        return ExerciseSummaryResult.success(date.toString(), planned, actual, difference, rate);
    }
}
