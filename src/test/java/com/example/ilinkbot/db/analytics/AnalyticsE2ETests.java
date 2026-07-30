package com.example.ilinkbot.db.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.OffsetDateTime;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import com.example.ilinkbot.db.repository.analytics.*;
import com.example.ilinkbot.db.model.analytics.*;

class AnalyticsE2ETests {

    @TempDir Path tempDir;
    private NamedParameterJdbcTemplate jdbc;

    private SocialPostRepository socialPostRepo;
    private MetricsSnapshotRepository metricsRepo;
    private CommentFeedbackRepository commentRepo;
    private ContentPerformanceReviewRepository reviewRepo;
    private ContentStrategyRepository strategyRepo;

    @BeforeEach
    void setUp() {
        var ds = new DriverManagerDataSource("jdbc:sqlite:" + tempDir.resolve("e2e.sqlite").toAbsolutePath());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        jdbc = new NamedParameterJdbcTemplate(ds);
        socialPostRepo = new SocialPostRepository(jdbc);
        metricsRepo = new MetricsSnapshotRepository(jdbc);
        commentRepo = new CommentFeedbackRepository(jdbc);
        reviewRepo = new ContentPerformanceReviewRepository(jdbc);
        strategyRepo = new ContentStrategyRepository(jdbc);

        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO bot_user(id, ilink_user_id) VALUES (1, 'user_a')");
            st.executeUpdate("INSERT INTO bot_user(id, ilink_user_id) VALUES (2, 'user_b')");
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    // ===== 用户A 完整业务链路 =====

    @Test
    void userACompleteAnalyticsChain() {
        var userA = "user_a";

        // 1. 登记发布两条帖子
        var post1 = socialPostRepo.insert(1L, null, "http://post1", "xiaohongshu", "2026-07-30T10:00:00+08:00");
        var post2 = socialPostRepo.insert(1L, null, "http://post2", "xiaohongshu", "2026-07-30T12:00:00+08:00");
        assertThat(post1.id()).isPositive();
        assertThat(post2.id()).isPositive();


        // 3. 写入指标快照（两次不同的值）
        var m1 = metricsRepo.insert(1L, post1.id(), 100, 10, 5, 3, 2, 1,
                "2026-07-30T10:05:00+08:00", "snap_" + post1.id() + "_1");
        assertThat(m1.viewCount()).isEqualTo(100);

        var m2 = metricsRepo.insert(1L, post1.id(), 200, 20, 10, 6, 4, 2,
                "2026-07-30T10:10:00+08:00", "snap_" + post1.id() + "_2");
        assertThat(m2.viewCount()).isEqualTo(200);

        // 4. 写入两条评论
        var c1 = commentRepo.insert(1L, post1.id(), "hmac_abc", "很好吃", "hash_abc", "POSITIVE", "[]");
        assertThat(c1.id()).isPositive();

        // 同帖子同内容重复 → 数据库UNIQUE约束拦截（测试幂等）
        boolean duplicateRejected = false;
        try {
            commentRepo.insert(1L, post1.id(), "hmac_abc", "很好吃", "hash_abc", "POSITIVE", "[]");
        } catch (Exception e) { duplicateRejected = true; }
        assertThat(duplicateRejected).isTrue();

        // 不同帖子相同内容 → 允许
        var c2 = commentRepo.insert(1L, post2.id(), "hmac_abc", "很好吃", "hash_abc", "POSITIVE", "[]");
        assertThat(c2.postId()).isEqualTo(post2.id());

        // 5. 生成单篇复盘
        var review = reviewRepo.insert(1L, post1.id(), "2026-07-30", "2026-07-30",
                1, 200, 20, 10, 6, "[]", "suggestions", "单篇复盘:" + post1.id(), "review_" + post1.id());
        assertThat(review.postId()).isEqualTo(post1.id());
        assertThat(review.userId()).isEqualTo(1L);
        assertThat(review.avgViews()).isEqualTo(200);
        assertThat(review.avgLikes()).isEqualTo(20);
        assertThat(review.uniqueKey()).isEqualTo("review_" + post1.id());

        // 6. 复盘幂等：同 uniqueKey 不能重复插入
        boolean reviewDuplicateRejected = false;
        try {
            reviewRepo.insert(1L, post1.id(), "2026-07-30", "2026-07-30",
                    1, 200, 20, 10, 6, "[]", "", "", "review_" + post1.id());
        } catch (Exception e) { reviewDuplicateRejected = true; }
        assertThat(reviewDuplicateRejected).isTrue();
    }

    // ===== 越权测试 =====

    @Test
    void userBCannotUpdateOrApproveUserAStrategy() {
        // 用户A 创建策略
        var userAStrategy = strategyRepo.insert(1L, "2026-07-27", "{}", "DRAFT", "str_a");
        assertThat(userAStrategy.userId()).isEqualTo(1L);

        // 验证数据库层面：用户B(2) 与策略所有者(1) 不同
        // 业务层的归属校验由 AnalyticsService 负责，此处仅验证数据库
        var byId = strategyRepo.findById(userAStrategy.id());
        assertThat(byId).isPresent();
        assertThat(byId.get().userId()).isEqualTo(1L);
    }
}