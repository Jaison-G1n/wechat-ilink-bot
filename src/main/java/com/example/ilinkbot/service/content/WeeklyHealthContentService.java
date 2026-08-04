package com.example.ilinkbot.service.content;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.model.content.dto.WeeklyContentPlan;
import com.example.ilinkbot.model.content.dto.WeeklyContentPlan.WeeklyContentResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 周健康内容计划持久化：只保存规划（DRAFT→CONFIRMED），不写 EnergyIn/ActivityRecord/Pantry。 */
@Service
@RequiredArgsConstructor
public class WeeklyHealthContentService {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final ClockProvider clockProvider;

    @Transactional
    public WeeklyContentResult saveDraft(long userId, String weekStart, String weekEnd, String overallGoal,
            WeeklyContentPlan plan, String uniqueKey) {
        Instant now = clockProvider.now();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("weekStart", weekStart)
                .addValue("weekEnd", weekEnd)
                .addValue("overallGoal", overallGoal == null ? "" : overallGoal)
                .addValue("planJson", toJson(plan.dailyPlans()))
                .addValue("status", "DRAFT")
                .addValue("uniqueKey", uniqueKey)
                .addValue("createdAt", now.toString())
                .addValue("updatedAt", now.toString());
        Long planId = jdbcTemplate.queryForObject("""
                INSERT INTO weekly_health_content_plan
                    (user_id, week_start, week_end, overall_goal, plan_json, status, unique_key,
                     created_at, updated_at, version)
                VALUES
                    (:userId, :weekStart, :weekEnd, :overallGoal, :planJson, :status, :uniqueKey,
                     :createdAt, :updatedAt, 1)
                RETURNING id
                """, params, Long.class);
        saveDays(planId, plan);
        return resultOf(planId, plan, List.of(), "DRAFT");
    }

    @Transactional
    public void confirm(long planId, long userId) {
        int updated = jdbcTemplate.update("""
                UPDATE weekly_health_content_plan
                SET status = 'CONFIRMED', updated_at = :now, version = version + 1
                WHERE id = :id AND user_id = :userId AND status = 'DRAFT'
                """, new MapSqlParameterSource("id", planId)
                .addValue("userId", userId).addValue("now", clockProvider.now().toString()));
        if (updated != 1) {
            throw new IllegalStateException("weekly plan cannot be confirmed");
        }
    }

    @Transactional
    public void cancel(long planId, long userId) {
        jdbcTemplate.update("""
                UPDATE weekly_health_content_plan
                SET status = 'CANCELLED', updated_at = :now, version = version + 1
                WHERE id = :id AND user_id = :userId AND status = 'DRAFT'
                """, new MapSqlParameterSource("id", planId)
                .addValue("userId", userId).addValue("now", clockProvider.now().toString()));
    }

    @Transactional
    public void updateDay(long planId, long userId, int dayIndex,
            WeeklyContentPlan.DayPlan dayPlan) {
        String weekStart = jdbcTemplate.queryForObject(
                "SELECT week_start FROM weekly_health_content_plan WHERE id = :id AND user_id = :userId",
                new MapSqlParameterSource("id", planId).addValue("userId", userId), String.class);
        String date = LocalDate.parse(weekStart).plusDays(dayIndex).toString();
        int updated = jdbcTemplate.update("""
                UPDATE weekly_health_content_day
                SET day_json = :dayJson, updated_at = :now
                WHERE weekly_plan_id = :planId
                  AND plan_date = :date
                """, new MapSqlParameterSource("planId", planId)
                .addValue("userId", userId)
                .addValue("date", date)
                .addValue("dayJson", toJson(dayPlan))
                .addValue("now", clockProvider.now().toString()));
        if (updated != 1) {
            throw new IllegalStateException("day plan not found");
        }
    }

    public Optional<Long> findActivePlanId(long userId, String weekStart) {
        List<Long> rows = jdbcTemplate.queryForList(
                "SELECT id FROM weekly_health_content_plan WHERE user_id = :userId AND week_start = :weekStart"
                        + " AND status IN ('DRAFT','CONFIRMED') ORDER BY id DESC LIMIT 1",
                new MapSqlParameterSource("userId", userId).addValue("weekStart", weekStart), Long.class);
        return rows.stream().findFirst();
    }

    public Optional<WeeklyContentPlan> loadPlan(long planId) {
        List<Map<String, Object>> planRows = jdbcTemplate.queryForList(
                "SELECT week_start, week_end, overall_goal FROM weekly_health_content_plan WHERE id = :planId",
                new MapSqlParameterSource("planId", planId));
        if (planRows.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> plan = planRows.get(0);
        List<WeeklyContentPlan.DayPlan> days = jdbcTemplate.query(
                "SELECT day_json FROM weekly_health_content_day WHERE weekly_plan_id = :planId ORDER BY plan_date",
                new MapSqlParameterSource("planId", planId),
                (rs, rowNum) -> fromJsonDay(rs.getString("day_json")));
        return Optional.of(new WeeklyContentPlan(
                String.valueOf(plan.get("week_start")),
                String.valueOf(plan.get("week_end")),
                String.valueOf(plan.get("overall_goal")),
                days.stream().filter(java.util.Objects::nonNull).toList(),
                List.of(), List.of()));
    }

    private void saveDays(long planId, WeeklyContentPlan plan) {
        LocalDate start = LocalDate.parse(plan.weekStart());
        int index = 0;
        for (WeeklyContentPlan.DayPlan day : plan.dailyPlans()) {
            jdbcTemplate.update("""
                    INSERT INTO weekly_health_content_day
                        (weekly_plan_id, plan_date, day_json, status, created_at, updated_at)
                    VALUES
                        (:planId, :date, :dayJson, 'DRAFT', :now, :now)
                    """, new MapSqlParameterSource("planId", planId)
                    .addValue("date", start.plusDays(index).toString())
                    .addValue("dayJson", toJson(day))
                    .addValue("now", clockProvider.now().toString()));
            index++;
        }
    }

    private WeeklyContentResult resultOf(long planId, WeeklyContentPlan plan,
            List<com.example.ilinkbot.knowledge.KnowledgeCitation> citations, String status) {
        return new WeeklyContentResult(planId, plan.weekStart(), plan.weekEnd(), plan.overallGoal(),
                plan.dailyPlans(), citations, status);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            return "{}";
        }
    }

    private WeeklyContentPlan.DayPlan fromJsonDay(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(value, WeeklyContentPlan.DayPlan.class);
        } catch (Exception exception) {
            return null;
        }
    }
}
