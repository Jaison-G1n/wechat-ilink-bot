package com.example.ilinkbot.service.analytics;

import com.example.ilinkbot.config.NoteReportProperties;
import com.example.ilinkbot.db.model.analytics.NoteMetricsReportRecord;
import com.example.ilinkbot.db.model.analytics.MetricsSnapshotRecord;
import com.example.ilinkbot.db.model.analytics.SocialPostRecord;
import com.example.ilinkbot.db.repository.analytics.NoteMetricsReportRepository;
import com.example.ilinkbot.db.repository.analytics.MetricsSnapshotRepository;
import com.example.ilinkbot.db.repository.analytics.SocialPostRepository;
import com.example.ilinkbot.model.blogger.MyNoteMetrics;
import com.example.ilinkbot.model.blogger.MyNoteTrafficResult;
import com.example.ilinkbot.model.blogger.NoteMetricsReport;
import com.example.ilinkbot.model.blogger.NoteMetricsReport.NoteGain;
import com.example.ilinkbot.model.blogger.SavedNoteMetricsReport;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 生成小红书笔记数据报告：先刷新互动数据并落快照，再基于 post_metrics_snapshot
 * 汇总近 N 天变化（哪些笔记增长快），输出可直接推送到微信的文本。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NoteMetricsReportService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Pattern NOTE_ID_PATTERN = Pattern.compile("/explore/([^?&/]+)");

    private final MyNoteMetricsService myNoteMetricsService;
    private final BotUserResolver userResolver;
    private final SocialPostRepository socialPostRepository;
    private final MetricsSnapshotRepository metricsSnapshotRepository;
    private final NoteReportProperties properties;
    private final NoteMetricsReportRepository reportRepository;
    private final ObjectMapper objectMapper;

    public NoteMetricsReport buildReport(String ilinkUserId, Integer days) {
        int periodDays = days == null || days <= 0 ? properties.getDays() : Math.min(days, 90);
        if (!StringUtils.hasText(ilinkUserId)) {
            return NoteMetricsReport.failure("USER_CONTEXT_REQUIRED", "缺少用户上下文");
        }

        // 1. 刷新互动数据并写快照（失败不阻塞报告，继续用已有快照）
        Map<String, String> noteTitles = new HashMap<>();
        try {
            MyNoteTrafficResult refreshed =
                    myNoteMetricsService.queryMyNoteMetrics(ilinkUserId, properties.getFetchLimit());
            if (refreshed != null && refreshed.notes() != null) {
                refreshed.notes().forEach(note -> noteTitles.put(note.noteId(), note.title()));
            }
        } catch (RuntimeException exception) {
            log.warn("数据报告刷新笔记数据失败，使用已有快照 原因={}", exception.getMessage());
        }

        long userId;
        try {
            userId = userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (RuntimeException exception) {
            return NoteMetricsReport.failure("USER_CONTEXT_REQUIRED", exception.getMessage());
        }

        List<SocialPostRecord> posts = socialPostRepository.findByUserId(userId);
        if (posts.isEmpty()) {
            return NoteMetricsReport.failure("NO_POSTS", "还没有登记过的小红书笔记");
        }

        OffsetDateTime since = OffsetDateTime.now(ZoneOffset.UTC).minusDays(periodDays);
        List<NoteGain> gains = new ArrayList<>();
        int noteCount = 0;
        int totalLikes = 0;
        int totalCollects = 0;
        int totalComments = 0;
        int totalShares = 0;

        for (SocialPostRecord post : posts) {
            List<MetricsSnapshotRecord> snapshots = metricsSnapshotRepository.findByPostId(post.id());
            if (snapshots.isEmpty()) {
                continue;
            }
            MetricsSnapshotRecord latest = snapshots.getFirst();
            MetricsSnapshotRecord baseline = baseline(snapshots, since);
            noteCount++;
            totalLikes += latest.likeCount();
            totalCollects += latest.collectCount();
            totalComments += latest.commentCount();
            totalShares += latest.shareCount();
            gains.add(new NoteGain(
                    titleOf(post, noteTitles),
                    post.postUrl(),
                    Math.max(0, latest.likeCount() - baseline.likeCount()),
                    Math.max(0, latest.collectCount() - baseline.collectCount()),
                    Math.max(0, latest.commentCount() - baseline.commentCount()),
                    Math.max(0, latest.shareCount() - baseline.shareCount())));
        }

        if (noteCount == 0) {
            return NoteMetricsReport.failure("NO_METRICS", "还没有笔记互动数据，请先查询一次笔记数据");
        }

        gains.sort(Comparator.comparingInt(NoteGain::totalGrowth).reversed());
        List<NoteGain> top = gains.stream().limit(properties.getTopNotes()).toList();
        String text = format(periodDays, noteCount, totalLikes, totalCollects,
                totalComments, totalShares, top);
        log.info("笔记数据报告生成完成 userHash={} noteCount={} days={}",
                mask(ilinkUserId), noteCount, periodDays);
        return NoteMetricsReport.success(periodDays, noteCount, totalLikes, totalCollects,
                totalComments, totalShares, top, text);
    }

    /** 把一份成功的日报存档（每人每天一条，重复生成覆盖当天）。 */
    public void saveReport(String ilinkUserId, NoteMetricsReport report) {
        if (report == null || !report.success()) {
            return;
        }
        long userId = userResolver.requireDatabaseUserId(ilinkUserId);
        String reportDate = LocalDate.now(ZONE).toString();
        reportRepository.upsert(new NoteMetricsReportRecord(
                0, userId, reportDate, report.periodDays(), report.noteCount(),
                report.totalLikes(), report.totalCollects(), report.totalComments(),
                report.totalShares(), toJson(report.topGainers()),
                report.text() == null ? "" : report.text(), null, null));
        log.info("笔记数据日报已存档 userHash={} date={} noteCount={}",
                mask(ilinkUserId), reportDate, report.noteCount());
    }

    /** 查询历史存档日报；date 为空返回最近一份。 */
    public SavedNoteMetricsReport findSavedReport(String ilinkUserId, String date) {
        if (!StringUtils.hasText(ilinkUserId)) {
            return SavedNoteMetricsReport.failure("USER_CONTEXT_REQUIRED", "缺少用户上下文");
        }
        long userId = userResolver.requireDatabaseUserId(ilinkUserId);
        Optional<NoteMetricsReportRecord> row = StringUtils.hasText(date)
                ? reportRepository.findByUserAndDate(userId, date.trim())
                : reportRepository.findLatestByUser(userId);
        if (row.isEmpty()) {
            return SavedNoteMetricsReport.failure("REPORT_NOT_FOUND",
                    StringUtils.hasText(date)
                            ? "该日期没有存档日报（格式 YYYY-MM-DD，如 2026-08-04）"
                            : "还没有存档的日报，每天 09:00 推送时会自动存档");
        }
        NoteMetricsReportRecord record = row.get();
        return SavedNoteMetricsReport.ok(record.reportDate(), record.periodDays(), record.reportText());
    }

    private String toJson(List<NoteGain> gains) {
        if (gains == null || gains.isEmpty()) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(gains);
        } catch (JsonProcessingException exception) {
            return "[]";
        }
    }

    /** snapshots 按 snapshot_time DESC；取窗口内最早一条作为对比基线，没有则用最早一条。 */
    private MetricsSnapshotRecord baseline(List<MetricsSnapshotRecord> snapshots, OffsetDateTime since) {
        for (int index = snapshots.size() - 1; index >= 0; index--) {
            MetricsSnapshotRecord record = snapshots.get(index);
            if (record.snapshotTime() == null || !record.snapshotTime().isBefore(since)) {
                return record;
            }
        }
        return snapshots.getLast();
    }

    private String titleOf(SocialPostRecord post, Map<String, String> noteTitles) {
        Matcher matcher = NOTE_ID_PATTERN.matcher(post.postUrl() == null ? "" : post.postUrl());
        if (matcher.find()) {
            String title = noteTitles.get(matcher.group(1));
            if (StringUtils.hasText(title)) {
                return title;
            }
        }
        return "笔记";
    }

    private String format(int days, int noteCount, int totalLikes, int totalCollects,
            int totalComments, int totalShares, List<NoteGain> top) {
        StringBuilder sb = new StringBuilder();
        sb.append("📊 小红书笔记数据报告（近").append(days).append("天）\n");
        sb.append("统计时间：").append(LocalDate.now(ZONE)).append("\n");
        sb.append("有数据笔记：").append(noteCount).append(" 篇\n");
        sb.append("当前互动：赞 ").append(totalLikes)
                .append(" / 藏 ").append(totalCollects)
                .append(" / 评 ").append(totalComments)
                .append(" / 分享 ").append(totalShares).append("\n");
        if (top.isEmpty()) {
            sb.append("增长最快：暂无变化数据");
        } else {
            sb.append("增长最快：\n");
            int rank = 1;
            for (NoteGain gain : top) {
                sb.append(rank++).append(". ").append(shortTitle(gain.title()))
                        .append("（+").append(gain.likeGrowth()).append("赞")
                        .append(" +").append(gain.collectGrowth()).append("藏")
                        .append(" +").append(gain.commentGrowth()).append("评")
                        .append(" +").append(gain.shareGrowth()).append("分享）\n");
            }
        }
        return sb.toString().trim();
    }

    private String shortTitle(String title) {
        if (!StringUtils.hasText(title)) {
            return "笔记";
        }
        return title.codePointCount(0, title.length()) > 20
                ? title.substring(0, title.offsetByCodePoints(0, 20)) + "…"
                : title;
    }

    private String mask(String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        int length = value.length();
        if (length <= 4) {
            return "****";
        }
        return value.substring(0, 2) + "****" + value.substring(length - 2);
    }
}
