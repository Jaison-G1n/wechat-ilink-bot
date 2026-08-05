package com.example.ilinkbot.service.conversation;

import com.example.ilinkbot.context.EphemeralContextStore;
import com.example.ilinkbot.db.model.EphemeralContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * follow-up 提案：确认类业务的"上一轮提议 → 用户确认"上下文，持久化到 ephemeral_context。
 * DB 是唯一真相，消费走原子抢占，多实例/重启后仍可续接；对外 register/handle 行为不变。
 */
@Slf4j
@Service
public class FollowUpConversationService {

    public static final String SUBTITLE_VIDEO_CONFIRMATION = "SUBTITLE_VIDEO_CONFIRMATION";
    public static final String DINNER_RECIPE_INSTRUCTIONS = "DINNER_RECIPE_INSTRUCTIONS";
    public static final String EXPIRED_VIDEO_REPLY = "之前的字幕视频请求已经过期，请重新发起一次语音回答。";

    private static final String CONTEXT_TYPE = "FOLLOW_UP";
    private static final Set<String> AFFIRMATIVE_REPLIES = Set.of(
            "是", "是的", "要", "要的", "需要", "可以", "好", "好的", "生成", "生成吧", "生成视频", "帮我生成"
    );
    private static final Set<String> NEGATIVE_REPLIES = Set.of(
            "不", "不是", "不用", "不用了", "不需要", "取消", "算了", "不生成"
    );
    private static final Duration MIN_TOMBSTONE_TTL = Duration.ofMinutes(1);

    private final EphemeralContextStore store;
    private final ObjectMapper objectMapper;
    private final List<FollowUpActionHandler> handlers;
    private final Duration defaultContextTtl;
    private final Clock clock;

    @Autowired
    public FollowUpConversationService(
            EphemeralContextStore store,
            ObjectMapper objectMapper,
            List<FollowUpActionHandler> handlers,
            @Value("${follow-up.context-ttl:10m}") Duration contextTtl
    ) {
        this(store, objectMapper, handlers, contextTtl, Clock.systemUTC());
    }

    public FollowUpConversationService(
            EphemeralContextStore store,
            ObjectMapper objectMapper,
            List<FollowUpActionHandler> handlers,
            Duration contextTtl,
            Clock clock
    ) {
        if (contextTtl == null || contextTtl.isNegative()) {
            throw new IllegalArgumentException("follow-up context TTL must not be negative");
        }
        this.store = Objects.requireNonNull(store, "ephemeral context store must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.handlers = handlers == null ? List.of() : List.copyOf(handlers);
        this.defaultContextTtl = contextTtl;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public <P> String register(
            String userId,
            String type,
            P payload,
            Duration ttl,
            String summary,
            List<Option<P>> options
    ) {
        if (!StringUtils.hasText(userId)) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        if (!StringUtils.hasText(type)) {
            throw new IllegalArgumentException("follow-up type must not be blank");
        }
        if (!StringUtils.hasText(summary)) {
            throw new IllegalArgumentException("summary must not be blank");
        }
        if (ttl == null || ttl.isNegative()) {
            throw new IllegalArgumentException("follow-up TTL must not be negative");
        }
        if (options == null || options.isEmpty() || options.size() > 2) {
            throw new IllegalArgumentException("follow-up proposal must contain one or two options");
        }

        Instant now = Instant.now(clock);
        List<OptionMeta> metadata = options.stream()
                .map(option -> new OptionMeta(option.actionName(), option.label(), option.acceptedReplies()))
                .toList();
        store.save(userId, CONTEXT_TYPE, safeType(type), payload, summary.trim(), toJson(metadata), ttl, now);
        log.info(
                "Follow-up proposal registered user={} type={} optionCount={} ttlSeconds={}",
                mask(userId),
                safeType(type),
                metadata.size(),
                ttl.toSeconds()
        );
        return formatProposal(summary.trim(), options);
    }

    public <P> String register(String userId, String type, P payload, String summary, List<Option<P>> options) {
        return register(userId, type, payload, defaultContextTtl, summary, options);
    }

    public Optional<String> handle(String userId, String text) {
        if (!StringUtils.hasText(userId) || !StringUtils.hasText(text)) {
            return Optional.empty();
        }
        Instant now = Instant.now(clock);
        String normalized = normalize(text);
        boolean affirmative = AFFIRMATIVE_REPLIES.contains(normalized);
        boolean negative = NEGATIVE_REPLIES.contains(normalized);
        Optional<Integer> selected = selectedIndex(normalized);

        EphemeralContext row = store.find(userId, CONTEXT_TYPE).orElse(null);
        if (row == null) {
            return Optional.empty();
        }
        List<OptionMeta> options = decodeOptions(row.optionsJson());
        Optional<Integer> contextualIndex = contextualOptionIndex(options, normalized);

        if (!"PENDING".equals(row.status())) {
            if (!row.expiresAt().isAfter(now)) {
                store.delete(userId, CONTEXT_TYPE);
                return Optional.empty();
            }
            boolean relevant = affirmative || negative || selected.isPresent() || contextualIndex.isPresent();
            if (!relevant) {
                return Optional.empty();
            }
            return Optional.of(tombstoneReply(row.status(), row.contextKey()));
        }

        if (!row.expiresAt().isAfter(now)) {
            if (affirmative || negative || selected.isPresent() || contextualIndex.isPresent()) {
                store.claimExpired(row.id(), userId, now, now.plus(tombstoneTtl()));
                return Optional.of(tombstoneReply("EXPIRED", row.contextKey()));
            }
            return Optional.empty();
        }

        if (negative) {
            store.claimPending(row.id(), userId, "CANCELLED", -1, now, now.plus(tombstoneTtl()));
            return Optional.of(cancelReply(row.contextKey()));
        }

        Integer selectedIndex = null;
        if (contextualIndex.isPresent()) {
            selectedIndex = contextualIndex.get();
        } else if (selected.isPresent()) {
            int index = selected.get();
            if (index >= options.size()) {
                return Optional.of("当前没有这个选项，请重新选择。\n" + formatMetaOptions(options));
            }
            selectedIndex = index;
        } else if (affirmative) {
            if (options.size() > 1) {
                return Optional.of("我还不确定你想选哪一个，请回复 1 或 2。\n" + formatMetaOptions(options));
            }
            selectedIndex = 0;
        } else {
            return Optional.empty();
        }

        if (!store.claimPending(row.id(), userId, "CONSUMED", selectedIndex, now, now.plus(tombstoneTtl()))) {
            EphemeralContext after = store.find(userId, CONTEXT_TYPE).orElse(null);
            if (after != null && "CONSUMED".equals(after.status())) {
                return Optional.of("这个请求已经处理过了，请不要重复提交。");
            }
            return Optional.empty();
        }
        return Optional.of(execute(userId, row, options.get(selectedIndex)));
    }

    private String execute(String userId, EphemeralContext row, OptionMeta option) {
        FollowUpActionHandler handler = handlerFor(row.contextKey());
        log.info("Follow-up action started user={} type={} action={}",
                mask(userId), row.contextKey(), option.actionName());
        try {
            if (handler == null) {
                return "刚才的任务没有得到有效结果，可以稍后再试一次。";
            }
            String reply = handler.execute(userId, option.actionName(), row.payloadJson());
            if (!StringUtils.hasText(reply)) {
                return "刚才的任务没有得到有效结果，可以稍后再试一次。";
            }
            return reply;
        } catch (RuntimeException exception) {
            log.warn("Follow-up action failed user={} type={} action={} exceptionType={}",
                    mask(userId), row.contextKey(), option.actionName(), exception.getClass().getSimpleName());
            return "刚才的任务没有执行成功，可以稍后再试一次。";
        }
    }

    private FollowUpActionHandler handlerFor(String type) {
        for (FollowUpActionHandler handler : handlers) {
            if (handler.followUpType().equals(type)) {
                return handler;
            }
        }
        return null;
    }

    private Duration tombstoneTtl() {
        return defaultContextTtl.compareTo(MIN_TOMBSTONE_TTL) < 0 ? MIN_TOMBSTONE_TTL : defaultContextTtl;
    }

    private String tombstoneReply(String status, String type) {
        if ("EXPIRED".equals(status) && SUBTITLE_VIDEO_CONFIRMATION.equals(type)) {
            return EXPIRED_VIDEO_REPLY;
        }
        return switch (status) {
            case "EXPIRED" -> "之前的确认请求已经过期，请重新发起。";
            case "CANCELLED" -> cancelReply(type);
            default -> "这个请求已经处理过了，请不要重复提交。";
        };
    }

    private String cancelReply(String type) {
        return SUBTITLE_VIDEO_CONFIRMATION.equals(type)
                ? "已取消，不会生成字幕视频。"
                : "好，没问题。之后需要时再告诉我就可以。";
    }

    private <P> String formatProposal(String summary, List<Option<P>> options) {
        if (options.size() == 1) {
            return summary + "\n\n要我帮你" + options.getFirst().label() + "吗？";
        }
        return summary + "\n\n你想让我：\n" + formatOptions(options) + "\n回复 1 或 2 就可以。";
    }

    private <P> String formatOptions(List<Option<P>> options) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < options.size(); index++) {
            if (index > 0) {
                result.append('\n');
            }
            result.append(index + 1).append(". ").append(options.get(index).label());
        }
        return result.toString();
    }

    private String formatMetaOptions(List<OptionMeta> options) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < options.size(); index++) {
            if (index > 0) {
                result.append('\n');
            }
            result.append(index + 1).append(". ").append(options.get(index).label());
        }
        return result.toString();
    }

    private Optional<Integer> selectedIndex(String text) {
        if ("1".equals(text) || "第一个".equals(text) || "选1".equals(text)) {
            return Optional.of(0);
        }
        if ("2".equals(text) || "第二个".equals(text) || "选2".equals(text)) {
            return Optional.of(1);
        }
        return Optional.empty();
    }

    private Optional<Integer> contextualOptionIndex(List<OptionMeta> options, String normalizedReply) {
        for (int index = 0; index < options.size(); index++) {
            if (options.get(index).acceptedReplies().contains(normalizedReply)) {
                return Optional.of(index);
            }
        }
        return Optional.empty();
    }

    private String normalize(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT).replaceAll("[，。！？!?\\s]", "");
    }

    private List<OptionMeta> decodeOptions(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<OptionMeta>>() {
            });
        } catch (Exception exception) {
            log.warn("Follow-up options metadata invalid, treating as empty", exception);
            return List.of();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("follow-up metadata serialization failed", exception);
        }
    }

    private String safeType(String value) {
        String sanitized = value.trim().replaceAll("[^A-Za-z0-9_.-]", "_");
        return limit(sanitized, 80);
    }

    private String mask(String userId) {
        return Integer.toHexString(userId.hashCode());
    }

    private static String limit(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    public record Option<P>(
            String actionName,
            String label,
            Set<String> acceptedReplies,
            java.util.function.BiFunction<String, P, String> execution
    ) {
        public Option(String actionName, String label, java.util.function.BiFunction<String, P, String> execution) {
            this(actionName, label, Set.of(), execution);
        }

        public Option {
            if (!StringUtils.hasText(actionName)) {
                throw new IllegalArgumentException("action name must not be blank");
            }
            if (!StringUtils.hasText(label)) {
                throw new IllegalArgumentException("option label must not be blank");
            }
            actionName = limit(actionName.trim().replaceAll("[^A-Za-z0-9_.-]", "_"), 80);
            label = limit(label.trim(), 40);
            Set<String> normalizedReplies = new HashSet<>();
            if (acceptedReplies != null) {
                for (String reply : acceptedReplies) {
                    String normalized = normalizeReply(reply);
                    if (StringUtils.hasText(normalized)) {
                        normalizedReplies.add(normalized);
                    }
                }
            }
            acceptedReplies = Set.copyOf(normalizedReplies);
            execution = Objects.requireNonNull(execution, "follow-up execution must not be null");
        }
    }

    private static String normalizeReply(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT).replaceAll("[，。！？!?\\s]", "");
    }

    private record OptionMeta(String actionName, String label, Set<String> acceptedReplies) {
    }
}
