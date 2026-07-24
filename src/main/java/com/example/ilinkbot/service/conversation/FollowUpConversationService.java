package com.example.ilinkbot.service.conversation;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class FollowUpConversationService {

    public static final String SUBTITLE_VIDEO_CONFIRMATION = "SUBTITLE_VIDEO_CONFIRMATION";
    public static final String DINNER_RECIPE_INSTRUCTIONS = "DINNER_RECIPE_INSTRUCTIONS";
    public static final String EXPIRED_VIDEO_REPLY = "之前的字幕视频请求已经过期，请重新发起一次语音回答。";

    private static final Set<String> AFFIRMATIVE_REPLIES = Set.of(
            "是", "是的", "要", "要的", "需要", "可以", "好", "好的", "生成", "生成吧", "生成视频", "帮我生成"
    );
    private static final Set<String> NEGATIVE_REPLIES = Set.of(
            "不", "不是", "不用", "不用了", "不需要", "取消", "算了", "不生成"
    );
    private static final Duration MIN_TOMBSTONE_TTL = Duration.ofMinutes(1);

    private final Duration defaultContextTtl;
    private final Clock clock;
    private final ConcurrentMap<String, ConversationEntry> entries = new ConcurrentHashMap<>();

    @Autowired
    public FollowUpConversationService(@Value("${follow-up.context-ttl:10m}") Duration contextTtl) {
        this(contextTtl, Clock.systemUTC());
    }

    FollowUpConversationService(Duration contextTtl, Clock clock) {
        if (contextTtl == null || contextTtl.isNegative()) {
            throw new IllegalArgumentException("follow-up context TTL must not be negative");
        }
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

        cleanupTombstones();
        Instant createdAt = Instant.now(clock);
        List<Option<?>> immutableOptions = List.copyOf(options);
        entries.put(userId, new PendingProposal(
                safeType(type),
                payload,
                immutableOptions,
                createdAt,
                createdAt.plus(ttl)
        ));
        log.info(
                "Follow-up proposal registered user={} type={} optionCount={} ttlSeconds={}",
                mask(userId),
                safeType(type),
                immutableOptions.size(),
                ttl.toSeconds()
        );
        return formatProposal(summary.trim(), immutableOptions);
    }

    public <P> String register(String userId, String type, P payload, String summary, List<Option<P>> options) {
        return register(userId, type, payload, defaultContextTtl, summary, options);
    }

    public Optional<String> handle(String userId, String text) {
        cleanupTombstones();
        if (!StringUtils.hasText(userId) || !StringUtils.hasText(text)) {
            return Optional.empty();
        }

        String normalized = normalize(text);
        boolean affirmative = AFFIRMATIVE_REPLIES.contains(normalized);
        boolean negative = NEGATIVE_REPLIES.contains(normalized);
        Optional<Integer> selectedIndex = selectedIndex(normalized);
        AtomicReference<PendingProposal> claimed = new AtomicReference<>();
        AtomicReference<String> immediateReply = new AtomicReference<>();
        Instant now = Instant.now(clock);

        entries.compute(userId, (ignored, entry) -> {
            if (entry == null) {
                return null;
            }
            if (entry instanceof Tombstone tombstone) {
                boolean contextualReply = tombstone.acceptedReplies().contains(normalized);
                if (!affirmative && !negative && selectedIndex.isEmpty() && !contextualReply) {
                    return null;
                }
                immediateReply.set(tombstoneReply(tombstone));
                return tombstone;
            }

            PendingProposal pending = (PendingProposal) entry;
            Optional<Integer> contextualIndex = contextualOptionIndex(pending.options(), normalized);
            if (!pending.expiresAt().isAfter(now)) {
                if (affirmative || negative || selectedIndex.isPresent() || contextualIndex.isPresent()) {
                    Tombstone tombstone = tombstone(pending, Resolution.EXPIRED, now);
                    immediateReply.set(tombstoneReply(tombstone));
                    return tombstone;
                }
                return null;
            }
            if (negative) {
                immediateReply.set(cancelReply(pending.type()));
                return tombstone(pending, Resolution.CANCELLED, now);
            }
            if (contextualIndex.isPresent()) {
                claimed.set(pending.withSelectedIndex(contextualIndex.get()));
                return tombstone(pending, Resolution.CONSUMED, now);
            }
            if (selectedIndex.isPresent()) {
                int index = selectedIndex.get();
                if (index >= pending.options().size()) {
                    immediateReply.set("当前没有这个选项，请重新选择。\n" + formatOptions(pending.options()));
                    return pending;
                }
                claimed.set(pending.withSelectedIndex(index));
                return tombstone(pending, Resolution.CONSUMED, now);
            }
            if (affirmative) {
                if (pending.options().size() > 1) {
                    immediateReply.set("我还不确定你想选哪一个，请回复 1 或 2。\n" + formatOptions(pending.options()));
                    return pending;
                }
                claimed.set(pending.withSelectedIndex(0));
                return tombstone(pending, Resolution.CONSUMED, now);
            }
            return null;
        });

        if (immediateReply.get() != null) {
            return Optional.of(immediateReply.get());
        }
        PendingProposal pending = claimed.get();
        if (pending == null) {
            return Optional.empty();
        }
        return Optional.of(execute(userId, pending));
    }

    private String execute(String userId, PendingProposal pending) {
        Option<?> option = pending.options().get(pending.selectedIndex());
        log.info("Follow-up action started user={} type={} action={}", mask(userId), pending.type(), option.actionName());
        try {
            String reply = apply(option, userId, pending.payload());
            if (!StringUtils.hasText(reply)) {
                return "刚才的任务没有得到有效结果，可以稍后再试一次。";
            }
            return reply;
        } catch (RuntimeException exception) {
            log.warn(
                    "Follow-up action failed user={} type={} action={} exceptionType={}",
                    mask(userId), pending.type(), option.actionName(), exception.getClass().getSimpleName()
            );
            log.debug("Follow-up action failure detail type={} action={}", pending.type(), option.actionName(), exception);
            return "刚才的任务没有执行成功，可以稍后再试一次。";
        }
    }

    @SuppressWarnings("unchecked")
    private <P> String apply(Option<?> rawOption, String userId, Object payload) {
        Option<P> option = (Option<P>) rawOption;
        return option.execution().apply(userId, (P) payload);
    }

    private Tombstone tombstone(PendingProposal pending, Resolution resolution, Instant now) {
        Duration ttl = defaultContextTtl.compareTo(MIN_TOMBSTONE_TTL) < 0 ? MIN_TOMBSTONE_TTL : defaultContextTtl;
        Set<String> acceptedReplies = pending.options().stream()
                .flatMap(option -> option.acceptedReplies().stream())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        return new Tombstone(pending.type(), acceptedReplies, resolution, now.plus(ttl));
    }

    private String tombstoneReply(Tombstone tombstone) {
        if (tombstone.resolution() == Resolution.EXPIRED
                && SUBTITLE_VIDEO_CONFIRMATION.equals(tombstone.type())) {
            return EXPIRED_VIDEO_REPLY;
        }
        return switch (tombstone.resolution()) {
            case EXPIRED -> "之前的确认请求已经过期，请重新发起。";
            case CANCELLED -> cancelReply(tombstone.type());
            case CONSUMED -> "这个请求已经处理过了，请不要重复提交。";
        };
    }

    private String cancelReply(String type) {
        return SUBTITLE_VIDEO_CONFIRMATION.equals(type)
                ? "已取消，不会生成字幕视频。"
                : "好，没问题。之后需要时再告诉我就可以。";
    }

    private String formatProposal(String summary, List<Option<?>> options) {
        if (options.size() == 1) {
            return summary + "\n\n要我帮你" + options.getFirst().label() + "吗？";
        }
        return summary + "\n\n你想让我：\n" + formatOptions(options) + "\n回复 1 或 2 就可以。";
    }

    private String formatOptions(List<Option<?>> options) {
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < options.size(); index++) {
            if (index > 0) result.append('\n');
            result.append(index + 1).append(". ").append(options.get(index).label());
        }
        return result.toString();
    }

    private Optional<Integer> selectedIndex(String text) {
        if ("1".equals(text) || "第一个".equals(text) || "选1".equals(text)) return Optional.of(0);
        if ("2".equals(text) || "第二个".equals(text) || "选2".equals(text)) return Optional.of(1);
        return Optional.empty();
    }

    private Optional<Integer> contextualOptionIndex(List<Option<?>> options, String normalizedReply) {
        for (int index = 0; index < options.size(); index++) {
            if (options.get(index).acceptedReplies().contains(normalizedReply)) {
                return Optional.of(index);
            }
        }
        return Optional.empty();
    }

    private String normalize(String text) {
        return normalizeReply(text);
    }

    private static String normalizeReply(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT).replaceAll("[，。！？!?\\s]", "");
    }

    private void cleanupTombstones() {
        Instant now = Instant.now(clock);
        entries.entrySet().removeIf(entry -> entry.getValue() instanceof Tombstone tombstone
                && !tombstone.expiresAt().isAfter(now));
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
            BiFunction<String, P, String> execution
    ) {
        public Option(String actionName, String label, BiFunction<String, P, String> execution) {
            this(actionName, label, Set.of(), execution);
        }

        public Option {
            if (!StringUtils.hasText(actionName)) throw new IllegalArgumentException("action name must not be blank");
            if (!StringUtils.hasText(label)) throw new IllegalArgumentException("option label must not be blank");
            actionName = limit(actionName.trim().replaceAll("[^A-Za-z0-9_.-]", "_"), 80);
            label = limit(label.trim(), 40);
            Set<String> normalizedReplies = new HashSet<>();
            if (acceptedReplies != null) {
                for (String reply : acceptedReplies) {
                    String normalized = normalizeReply(reply);
                    if (StringUtils.hasText(normalized)) normalizedReplies.add(normalized);
                }
            }
            acceptedReplies = Set.copyOf(normalizedReplies);
            execution = Objects.requireNonNull(execution, "follow-up execution must not be null");
        }
    }

    private sealed interface ConversationEntry permits PendingProposal, Tombstone { }

    private record PendingProposal(
            String type,
            Object payload,
            List<Option<?>> options,
            Instant createdAt,
            Instant expiresAt,
            int selectedIndex
    ) implements ConversationEntry {
        private PendingProposal(String type, Object payload, List<Option<?>> options, Instant createdAt, Instant expiresAt) {
            this(type, payload, options, createdAt, expiresAt, -1);
        }

        private PendingProposal withSelectedIndex(int index) {
            return new PendingProposal(type, payload, options, createdAt, expiresAt, index);
        }
    }

    private record Tombstone(
            String type,
            Set<String> acceptedReplies,
            Resolution resolution,
            Instant expiresAt
    ) implements ConversationEntry { }

    private enum Resolution { CONSUMED, CANCELLED, EXPIRED }
}
