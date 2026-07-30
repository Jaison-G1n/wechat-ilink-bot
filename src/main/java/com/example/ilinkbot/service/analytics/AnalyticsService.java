package com.example.ilinkbot.service.analytics;

import com.example.ilinkbot.db.model.analytics.CommentFeedbackRecord;
import com.example.ilinkbot.db.model.analytics.ContentPerformanceReviewRecord;
import com.example.ilinkbot.db.model.analytics.ContentStrategyRecord;
import com.example.ilinkbot.db.model.analytics.MetricsSnapshotRecord;
import com.example.ilinkbot.db.model.analytics.SocialPostRecord;
import com.example.ilinkbot.db.repository.analytics.CommentFeedbackRepository;
import com.example.ilinkbot.db.repository.analytics.ContentPerformanceReviewRepository;
import com.example.ilinkbot.db.repository.analytics.ContentStrategyRepository;
import com.example.ilinkbot.db.repository.analytics.MetricsSnapshotRepository;
import com.example.ilinkbot.db.repository.analytics.SocialPostRepository;
import com.example.ilinkbot.db.repository.analytics.StrategyChangeLogRepository;
import com.example.ilinkbot.model.analytics.dto.PerformanceMetrics;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class AnalyticsService {

    @org.springframework.beans.factory.annotation.Value("${analytics.hmac-secret:ilink-analytics-hmac-key}")
    private String hmacSecret;
    private static final String HEALTH_SAFETY_KEY = "healthSafetyRules";

    private final BotUserResolver userResolver;
    private final SocialPostRepository socialPostRepository;
    private final MetricsSnapshotRepository metricsSnapshotRepository;
    private final CommentFeedbackRepository commentFeedbackRepository;
    private final ContentPerformanceReviewRepository contentPerformanceReviewRepository;
    private final ContentStrategyRepository contentStrategyRepository;
    private final StrategyChangeLogRepository strategyChangeLogRepository;
    private final ObjectMapper objectMapper;

    // ==================== 1. 登记已发布帖子 ====================

    @Transactional
    public SocialPostRecord registerPublishedPost(
            String ilinkUserId, Long draftId, String postUrl, String publishedAt) {
        long userId = resolveUserId(ilinkUserId);
        if (!StringUtils.hasText(postUrl) || !StringUtils.hasText(publishedAt)) {
            throw new IllegalArgumentException("POST_URL_AND_PUBLISHED_AT_REQUIRED");
        }
        if (draftId != null) {
            List<SocialPostRecord> existing = socialPostRepository.findByDraftId(draftId);
            for (SocialPostRecord p : existing) {
                if (p.userId() == userId && postUrl.equals(p.postUrl())) {
                    log.info("registerPublishedPost idempotent hit userId={} postId={}", userId, p.id());
                    return p;
                }
            }
        }
        SocialPostRecord record = socialPostRepository.insert(
                userId, draftId, postUrl, "XIAOHONGSHU", publishedAt);
        log.info("registerPublishedPost userId={} postId={} url={}", userId, record.id(), postUrl);
        return record;
    }

    // ==================== 2. 保存指标快照 ====================

    @Transactional
    public MetricsSnapshotRecord saveMetricsSnapshot(
            String ilinkUserId, long postId,
            int viewCount, int likeCount, int collectCount,
            int commentCount, int shareCount, int followerGrowth) {
        long userId = resolveUserId(ilinkUserId);
        SocialPostRecord post = socialPostRepository.findById(postId)
                .orElseThrow(() -> new IllegalArgumentException("POST_NOT_FOUND"));
        if (post.userId() != userId) {
            throw new IllegalArgumentException("POST_NOT_OWNED");
        }
        if (viewCount < 0 || likeCount < 0 || collectCount < 0
                || commentCount < 0 || shareCount < 0 || followerGrowth < 0) {
            throw new IllegalArgumentException("METRICS_NEGATIVE_NOT_ALLOWED");
        }
        String snapshotTime = OffsetDateTime.now(ZoneOffset.UTC).withNano(0).toString();
        String uniqueKey = sha256(
                postId + "_" +
                        viewCount + "_" +
                        likeCount + "_" +
                        collectCount + "_" +
                        commentCount + "_" +
                        shareCount + "_" +
                        followerGrowth
        );
        return metricsSnapshotRepository.findByPostIdAndUniqueKey(postId, uniqueKey)
                .orElseGet(() -> {
                    log.info("saveMetricsSnapshot postId={} views={}", postId, viewCount);
                    return metricsSnapshotRepository.insert(userId,postId, viewCount, likeCount,
                            collectCount, commentCount, shareCount, followerGrowth,
                            snapshotTime, uniqueKey);
                });
    }

    // ==================== 3. 保存评论 ====================

    @Transactional
    public CommentFeedbackRecord saveComment(
            String ilinkUserId, long postId, String rawContent, String commenterIdentity) {
        long userId = resolveUserId(ilinkUserId);
        SocialPostRecord post = socialPostRepository.findById(postId)
                .orElseThrow(() -> new IllegalArgumentException("POST_NOT_FOUND"));
        if (post.userId() != userId) {
            throw new IllegalArgumentException("POST_NOT_OWNED");
        }
        // 1. 匿名化 — 脱敏
        String anonymized = anonymize(rawContent);
        // 2. 生成HMAC标识 — 用于追踪同一匿名用户
        String hmacId = hmacSha256(commenterIdentity);
        // 3. 内容hash — 用于去重
        String contentHash = sha256(anonymized);
        // 4. 去重
        Optional<CommentFeedbackRecord> existing = commentFeedbackRepository.findByPostIdAndContentHash(postId, contentHash);
        if (existing.isPresent()) {
            log.info("saveComment duplicate ignored postId={} hash={}", postId, contentHash);
            return existing.get();
        }
        // 5. 情感分析
        String sentiment = detectSentiment(anonymized);
        // 6. 保存
 CommentFeedbackRecord saved = commentFeedbackRepository.insert(
        userId, postId, hmacId, anonymized, contentHash, sentiment, "[]");
        log.info("saveComment postId={} sentiment={} hash={}", postId, sentiment, contentHash);
        return saved;
    }

    // ==================== 4. 计算表现指标 ====================

    @Transactional(readOnly = true)
    public PerformanceMetrics calculatePerformance(
            long viewCount, int likeCount, int collectCount,
            int commentCount, int shareCount, int followerGrowth) {
        if (viewCount <= 0) {
            return new PerformanceMetrics(0.0, 0.0, 0.0, 0.0, 0.0);
        }
        double vc = (double) viewCount;
        double likeRate = Math.round((double) likeCount / vc * 10000.0) / 100.0;
        double collectRate = Math.round((double) collectCount / vc * 10000.0) / 100.0;
        double commentRate = Math.round((double) commentCount / vc * 10000.0) / 100.0;
        double shareRate = Math.round((double) shareCount / vc * 10000.0) / 100.0;
        double followerGrowthRate = Math.round((double) followerGrowth / vc * 10000.0) / 100.0;
        return new PerformanceMetrics(likeRate, collectRate, commentRate, shareRate, followerGrowthRate);
    }

    // ==================== 5. 生成复盘 ====================

    @Transactional
    public ContentPerformanceReviewRecord generateSinglePostReview(String ilinkUserId, long postId) {
        long userId = resolveUserId(ilinkUserId);
        SocialPostRecord post = socialPostRepository.findById(postId)
                .orElseThrow(() -> new IllegalArgumentException("POST_NOT_FOUND"));
        if (post.userId() != userId) throw new IllegalArgumentException("POST_NOT_OWNED");
        MetricsSnapshotRecord latest = metricsSnapshotRepository.findLatestByPostId(postId)
                .orElseThrow(() -> new IllegalArgumentException("NO_METRICS_FOR_POST"));
        String dateStr = post.publishedAt().toString().substring(0, 10);
        String uniqueKey = "single_" + dateStr + "_" + postId;
        ContentPerformanceReviewRecord existing = contentPerformanceReviewRepository
                .findByUniqueKey(userId, uniqueKey).orElse(null);
        if (existing != null) {
            log.info("generateSinglePostReview idempotent hit postId={} reviewId={}", postId, existing.id());
            return existing;
        }
        PerformanceMetrics pm = calculatePerformance(latest.viewCount(), latest.likeCount(),
                latest.collectCount(), latest.commentCount(), latest.shareCount(), latest.followerGrowth());
        String suggestions = "点赞率=" + pm.likeRate() + "%,收藏率=" + pm.collectRate()
                + "%,评论率=" + pm.commentRate() + "%";
        return contentPerformanceReviewRepository.insert(userId, postId,dateStr, dateStr, 1,
                latest.viewCount(), latest.likeCount(), latest.collectCount(), latest.commentCount(),
                "[]", suggestions, "单篇复盘:" + postId, uniqueKey);
    }

    @Transactional
    public ContentPerformanceReviewRecord generateDailyReview(String ilinkUserId, String date) {
        long userId = resolveUserId(ilinkUserId);
        List<SocialPostRecord> posts = socialPostRepository.findByUserId(userId);
        List<SocialPostRecord> dayPosts = posts.stream()
                .filter(p -> p.publishedAt() != null && p.publishedAt().toString().startsWith(date))
                .toList();
        if (dayPosts.isEmpty()) throw new IllegalArgumentException("NO_POSTS_ON_DATE");
        return buildAggregatedReview(userId, date, date, dayPosts, "daily_" + date);
    }

    @Transactional
    public ContentPerformanceReviewRecord generateWeeklyReview(
            String ilinkUserId, String weekStart, String weekEnd) {
        long userId = resolveUserId(ilinkUserId);
        List<SocialPostRecord> posts = socialPostRepository.findByUserId(userId);
        List<SocialPostRecord> weekPosts = posts.stream()
                .filter(p -> p.publishedAt() != null
                        && p.publishedAt().toString().substring(0, 10).compareTo(weekStart) >= 0
                        && p.publishedAt().toString().substring(0, 10).compareTo(weekEnd) <= 0)
                .toList();
        if (weekPosts.isEmpty()) throw new IllegalArgumentException("NO_POSTS_IN_WEEK");
        return buildAggregatedReview(userId, weekStart, weekEnd, weekPosts,
                "weekly_" + weekStart + "_" + weekEnd);
    }

    private ContentPerformanceReviewRecord buildAggregatedReview(
            long userId,String periodStart, String periodEnd,
            List<SocialPostRecord> posts, String uniqueKey) {
        int postCount = 0;
        long sumViews = 0, sumLikes = 0, sumCollects = 0, sumComments = 0;
        for (SocialPostRecord sp : posts) {
            Optional<MetricsSnapshotRecord> m = metricsSnapshotRepository.findLatestByPostId(sp.id());
            if (m.isPresent()) {
                postCount++;
                sumViews += m.get().viewCount();
                sumLikes += m.get().likeCount();
                sumCollects += m.get().collectCount();
                sumComments += m.get().commentCount();
            }
        }
        if (postCount == 0) throw new IllegalArgumentException("NO_METRICS_IN_PERIOD");
        return contentPerformanceReviewRepository.insert(userId,null,periodStart, periodEnd,
                postCount,
                (int) (sumViews / postCount),
                (int) (sumLikes / postCount),
                (int) (sumCollects / postCount),
                (int) (sumComments / postCount),
                "[]", "", "汇总复盘:" + periodStart + "~" + periodEnd, uniqueKey);
    }

    // ==================== 6. 更新策略 ====================

    @Transactional
 public ContentStrategyRecord updateStrategy(
         String ilinkUserId, long strategyId, String newStrategyJson) {
     long userId = resolveUserId(ilinkUserId);
        List<SocialPostRecord> posts = socialPostRepository.findByUserId(userId);
        if (posts.size() < 3) {
            throw new IllegalArgumentException("INSUFFICIENT_POSTS: need at least 3 published posts, have " + posts.size());
        }
     ContentStrategyRecord existing = contentStrategyRepository.findById(strategyId)
                .orElseThrow(() -> new IllegalArgumentException("STRATEGY_NOT_FOUND"));
        if (existing.userId() != userId) {
            throw new IllegalArgumentException("STRATEGY_NOT_OWNED");
        }
        validateWeightChanges(existing.strategyJson(), newStrategyJson);
        validateHealthSafetyPreserved(existing.strategyJson(), newStrategyJson);
        contentStrategyRepository.updateStrategyJson(strategyId, newStrategyJson);
        contentStrategyRepository.updateStatus(strategyId, "DRAFT");
        strategyChangeLogRepository.insert(strategyId, "strategy_json",
                existing.strategyJson(), newStrategyJson,
                "用户更新策略:" + userId, "PENDING");
        log.info("updateStrategy id={} userId={} pending", strategyId, userId);
        return contentStrategyRepository.findById(strategyId)
                .orElseThrow(() -> new IllegalStateException("STRATEGY_UPDATE_FAILED"));
    }

    // ==================== 7. 审批策略 ====================

 
    // ==================== 8. 获取当前策略 ====================
 
    @Transactional(readOnly = true)
    public ContentStrategyRecord getCurrentStrategy(String ilinkUserId) {
        long userId = resolveUserId(ilinkUserId);
        return contentStrategyRepository.findActiveStrategy(userId)
                .orElseThrow(() -> new IllegalArgumentException("NO_ACTIVE_STRATEGY"));
    }
    @Transactional
    public ContentStrategyRecord approveStrategy(String ilinkUserId, long strategyId) {
        long userId = resolveUserId(ilinkUserId);
        ContentStrategyRecord existing = contentStrategyRepository.findById(strategyId)
                .orElseThrow(() -> new IllegalArgumentException("STRATEGY_NOT_FOUND"));
        if (existing.userId() != userId) {
            throw new IllegalArgumentException("STRATEGY_NOT_OWNED");
        }
        contentStrategyRepository.updateStatus(strategyId, "ACTIVE");
        strategyChangeLogRepository.insert(strategyId, "status",
                existing.status(), "ACTIVE",
                "审批通过:" + userId, "APPLIED");
        log.info("approveStrategy id={} userId={}", strategyId, userId);
        return contentStrategyRepository.findById(strategyId)
                .orElseThrow(() -> new IllegalStateException("STRATEGY_APPROVE_FAILED"));
    }

    // ==================== 内部方法 ====================

    private long resolveUserId(String ilinkUserId) {
        return userResolver.requireDatabaseUserId(ilinkUserId);
    }

    static String anonymize(String content) {
        if (content == null) return "";
        return content
                .replaceAll("1[3-9]\\d{9}", "[PHONE]")
                .replaceAll("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}", "[EMAIL]")
                .replaceAll("https?://\\S+", "[URL]");
    }

     String hmacSha256(String input) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec keySpec = new SecretKeySpec(
                    hmacSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(keySpec);
            return bytesToHex(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new RuntimeException("HMAC generation failed", e);
        }
    }

    static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return bytesToHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    static String detectSentiment(String content) {
        if (!StringUtils.hasText(content)) return "NEUTRAL";
        String lower = content.toLowerCase();
        int pos = countKeywords(lower, "good", "great", "love", "amazing", "beautiful",
                "wonderful", "nice", "happy", "like", "excellent", "delicious", "healthy");
        int neg = countKeywords(lower, "bad", "terrible", "awful", "hate", "ugly",
                "poor", "worst", "disappointed", "boring", "disgusting", "sick");
        if (pos > neg) return "POSITIVE";
        if (neg > pos) return "NEGATIVE";
        return "NEUTRAL";
    }

    private static int countKeywords(String text, String... keywords) {
        int count = 0;
        for (String kw : keywords) {
            int idx = 0;
            while ((idx = text.indexOf(kw, idx)) != -1) {
                count++;
                idx += kw.length();
            }
        }
        return count;
    }

    private void validateWeightChanges(String oldJson, String newJson) {
        try {
            JsonNode oldNode = objectMapper.readTree(oldJson);
            JsonNode newNode = objectMapper.readTree(newJson);
            JsonNode oldWeights = oldNode.get("weights");
            JsonNode newWeights = newNode.get("weights");
            if (oldWeights == null && newWeights == null) return;
            if (oldWeights == null || newWeights == null) {
                throw new IllegalArgumentException("STRATEGY_WEIGHTS_NOT_FOUND");
            }
            Iterator<String> fields = oldWeights.fieldNames();
            while (fields.hasNext()) {
                String field = fields.next();
                JsonNode oldVal = oldWeights.get(field);
                JsonNode newVal = newWeights.get(field);
                if (oldVal != null && newVal != null) {
                    double diff = Math.abs(newVal.asDouble() - oldVal.asDouble());
                    if (diff > 15.0) {
                        throw new IllegalArgumentException(
                                "STRATEGY_WEIGHT_CHANGE_EXCEEDS_15_PCT:" + field + " changed by " + diff);
                    }
                }
            }
        } catch (Exception e) {
            if (e instanceof IllegalArgumentException) throw (IllegalArgumentException) e;
            throw new IllegalArgumentException("STRATEGY_JSON_PARSE_FAILED", e);
        }
    }

    private void validateHealthSafetyPreserved(String oldJson, String newJson) {
        try {
            JsonNode oldNode = objectMapper.readTree(oldJson);
            JsonNode newNode = objectMapper.readTree(newJson);
            JsonNode oldRules = oldNode.get(HEALTH_SAFETY_KEY);
            JsonNode newRules = newNode.get(HEALTH_SAFETY_KEY);
            if (oldRules == null && newRules == null) return;
            if (oldRules != null && newRules == null) {
                throw new IllegalArgumentException("HEALTH_SAFETY_RULES_CANNOT_BE_REMOVED");
            }
            if (oldRules != null && !oldRules.equals(newRules)) {
                throw new IllegalArgumentException("HEALTH_SAFETY_RULES_CANNOT_BE_OVERRIDDEN");
            }
        } catch (Exception e) {
            if (e instanceof IllegalArgumentException) throw (IllegalArgumentException) e;
            throw new IllegalArgumentException("STRATEGY_JSON_PARSE_FAILED", e);
        }
    }
}
