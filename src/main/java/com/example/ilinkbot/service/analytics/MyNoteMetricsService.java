package com.example.ilinkbot.service.analytics;

import com.example.ilinkbot.config.XiaohongshuMcpProperties;
import com.example.ilinkbot.db.model.analytics.SocialPostRecord;
import com.example.ilinkbot.db.repository.analytics.SocialPostRepository;
import com.example.ilinkbot.model.blogger.MyNoteMetrics;
import com.example.ilinkbot.model.blogger.MyNoteTrafficResult;
import com.example.ilinkbot.service.blogger.XiaohongshuMcpClient;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 查询当前用户自己发布的小红书笔记的互动数据（点赞/收藏/评论/分享）。
 * 数据来自 MCP get_my_profile，只读查询；快照写入 post_metrics_snapshot 供后续趋势分析。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MyNoteMetricsService {

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 30;
    private static final int MAX_DETAIL_FETCHES = 10;

    private final XiaohongshuMcpProperties properties;
    private final XiaohongshuMcpClient mcpClient;
    private final BotUserResolver userResolver;
    private final SocialPostRepository socialPostRepository;
    private final AnalyticsService analyticsService;
    private final ObjectMapper objectMapper;

    public MyNoteTrafficResult queryMyNoteMetrics(String ilinkUserId, Integer limit) {
        if (!properties.isEnabled()) {
            return MyNoteTrafficResult.failure("XHS_MCP_DISABLED", "小红书 MCP 未启用");
        }
        if (!StringUtils.hasText(ilinkUserId)) {
            return MyNoteTrafficResult.failure("USER_CONTEXT_REQUIRED", "缺少用户上下文");
        }
        long userId;
        try {
            userId = userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (RuntimeException exception) {
            return MyNoteTrafficResult.failure("USER_CONTEXT_REQUIRED", exception.getMessage());
        }

        String raw;
        try {
            raw = mcpClient.getMyProfile();
        } catch (RuntimeException exception) {
            log.warn("查询我的笔记数据失败 原因={}", exception.getMessage());
            return MyNoteTrafficResult.failure("XHS_MY_NOTE_METRICS_FETCH_FAILED",
                    "小红书数据获取失败：" + exception.getMessage());
        }

        List<MyNoteMetrics> notes;
        try {
            notes = parseNotes(raw);
        } catch (Exception exception) {
            log.warn("解析我的笔记数据失败 原因={}", exception.getMessage());
            return MyNoteTrafficResult.failure("XHS_MY_NOTE_METRICS_PARSE_FAILED",
                    "小红书数据解析失败");
        }

        int effectiveLimit = limit == null || limit <= 0 ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
        List<MyNoteMetrics> limited = notes.stream().limit(effectiveLimit).toList();
        limited.forEach(note -> persist(userId, ilinkUserId, note));
        log.info("我的笔记数据查询完成 userHash={} noteCount={} limit={}",
                mask(ilinkUserId), limited.size(), effectiveLimit);
        return MyNoteTrafficResult.success(limited);
    }

    private List<MyNoteMetrics> parseNotes(String raw) throws IOException {
        JsonNode root = objectMapper.readTree(raw);
        JsonNode feeds = root.path("feeds");
        List<MyNoteMetrics> notes = new ArrayList<>();
        if (!feeds.isArray()) {
            return notes;
        }
        for (JsonNode feed : feeds) {
            String noteId = feed.path("id").asText("");
            if (!StringUtils.hasText(noteId)) {
                continue;
            }
            JsonNode noteCard = feed.path("noteCard");
            JsonNode interact = noteCard.path("interactInfo");
            String xsecToken = feed.path("xsecToken").asText("");
            String url = "https://www.xiaohongshu.com/explore/" + noteId
                    + (StringUtils.hasText(xsecToken) ? "?xsec_token=" + xsecToken : "");
            MyNoteMetrics note = new MyNoteMetrics(
                    noteId,
                    noteCard.path("displayTitle").asText(""),
                    url,
                    parseCount(interact.path("likedCount").asText("")),
                    parseCount(interact.path("collectedCount").asText("")),
                    parseCount(interact.path("commentCount").asText("")),
                    parseCount(interact.path("sharedCount").asText("")));
            notes.add(notes.size() < MAX_DETAIL_FETCHES
                    ? enrichFromDetail(note, xsecToken)
                    : note);
        }
        return notes;
    }

    /**
     * 个人主页卡片只提供点赞数，收藏/评论/分享为空；
     * 用笔记详情页的 interactInfo 补齐准确数据（最多 MAX_DETAIL_FETCHES 篇，避免拖慢响应）。
     */
    private MyNoteMetrics enrichFromDetail(MyNoteMetrics note, String xsecToken) {
        if (!StringUtils.hasText(xsecToken)) {
            return note;
        }
        try {
            String detailRaw = mcpClient.getFeedDetail(note.noteId(), xsecToken);
            JsonNode interact = objectMapper.readTree(detailRaw)
                    .path("data").path("note").path("interactInfo");
            return new MyNoteMetrics(
                    note.noteId(),
                    note.title(),
                    note.noteUrl(),
                    parseCount(interact.path("likedCount").asText("")),
                    parseCount(interact.path("collectedCount").asText("")),
                    parseCount(interact.path("commentCount").asText("")),
                    parseCount(interact.path("sharedCount").asText("")));
        } catch (Exception exception) {
            log.warn("笔记详情互动数据获取失败 noteId={} 原因={}，使用主页数据",
                    note.noteId(), exception.getMessage());
            return note;
        }
    }

    /** 兼容 "123" 与 "1.2万"/"3.5千" 两种计数格式。 */
    static int parseCount(String raw) {
        if (!StringUtils.hasText(raw)) {
            return 0;
        }
        String text = raw.trim();
        double multiplier = 1;
        if (text.endsWith("万")) {
            multiplier = 10_000;
            text = text.substring(0, text.length() - 1);
        } else if (text.endsWith("千")) {
            multiplier = 1_000;
            text = text.substring(0, text.length() - 1);
        }
        text = text.replace(",", "").trim();
        try {
            return (int) Math.round(Double.parseDouble(text) * multiplier);
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    /** 快照落库失败不影响查询结果，仅记日志。 */
    private void persist(long userId, String ilinkUserId, MyNoteMetrics note) {
        try {
            SocialPostRecord post = socialPostRepository.findByUserIdAndNoteId(userId, note.noteId())
                    .orElseGet(() -> analyticsService.registerPublishedPost(
                            ilinkUserId, null, note.noteUrl(), OffsetDateTime.now().toString()));
            analyticsService.saveMetricsSnapshot(ilinkUserId, post.id(),
                    0, note.likeCount(), note.collectCount(), note.commentCount(), note.shareCount(), 0);
        } catch (RuntimeException exception) {
            log.warn("我的笔记数据持久化失败 noteId={} 原因={}", note.noteId(), exception.getMessage());
        }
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
