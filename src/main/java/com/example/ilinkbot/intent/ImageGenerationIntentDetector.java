package com.example.ilinkbot.intent;

import com.example.ilinkbot.config.ImageGenerationModelProperties;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@RequiredArgsConstructor
public class ImageGenerationIntentDetector {

    private static final List<String> NATURAL_PREFIXES = List.of(
            "帮我生成",
            "帮我画",
            "给我生成",
            "给我画",
            "生成图片",
            "生成照片",
            "生成一张",
            "画一张",
            "画一个",
            "画一下"
    );

    private static final List<String> NON_IMAGE_HINTS = List.of(
            "代码",
            "日报",
            "周报",
            "文章",
            "作文",
            "文案",
            "报告",
            "总结",
            "介绍",
            "故事",
            "台词",
            "回复",
            "邮件",
            "简历",
            "标题",
            "大纲",
            "方案"
    );

    private final ImageGenerationModelProperties properties;

    private final ConcurrentMap<String, String> recentSubjects = new ConcurrentHashMap<>();

    private final ConcurrentMap<String, String> recentPrompts = new ConcurrentHashMap<>();

    public boolean supports(String text) {
        return detect(null, text).isPresent();
    }

    public boolean supports(String userId, String text) {
        return detect(userId, text).isPresent();
    }

    public Optional<ImageGenerationIntent> detect(String userId, String text) {
        if (!StringUtils.hasText(text)) {
            return Optional.empty();
        }

        String normalized = text.trim();
        Optional<ImageGenerationIntent> explicit = detectExplicit(normalized);
        if (explicit.isPresent()) {
            return remember(userId, explicit.get());
        }

        Optional<ImageGenerationIntent> revision = detectRevision(userId, normalized);
        if (revision.isPresent()) {
            return remember(userId, revision.get());
        }

        Optional<ImageGenerationIntent> natural = detectNatural(userId, normalized);
        return natural.flatMap(intent -> remember(userId, intent));
    }

    private Optional<ImageGenerationIntent> detectExplicit(String text) {
        if (properties.getCommandPrefixes() == null) {
            return Optional.empty();
        }

        for (String prefix : properties.getCommandPrefixes()) {
            if (StringUtils.hasText(prefix) && text.startsWith(prefix)) {
                return Optional.of(new ImageGenerationIntent(text.substring(prefix.length()).trim(), true));
            }
        }
        return Optional.empty();
    }

    private Optional<ImageGenerationIntent> detectNatural(String userId, String text) {
        if (looksLikeNonImageGeneration(text)) {
            return Optional.empty();
        }

        for (String prefix : NATURAL_PREFIXES) {
            if (text.startsWith(prefix)) {
                String prompt = text.substring(prefix.length()).trim();
                prompt = stripLeadingParticles(prompt);
                prompt = resolvePronoun(userId, prompt);
                return Optional.of(new ImageGenerationIntent(prompt, false));
            }
        }
        return Optional.empty();
    }

    private Optional<ImageGenerationIntent> detectRevision(String userId, String text) {
        if (!StringUtils.hasText(userId)) {
            return Optional.empty();
        }

        String lastPrompt = recentPrompts.get(userId);
        if (!StringUtils.hasText(lastPrompt) || !looksLikeImageRevision(text)) {
            return Optional.empty();
        }

        String editInstruction = normalizeEditInstruction(text);
        if (!StringUtils.hasText(editInstruction)) {
            editInstruction = "进行适度调整，保持主体一致";
        }
        String requestedSize = detectRequestedSize(text).orElse(null);
        String revisedPrompt = lastPrompt;
        if (!isOnlySizeInstruction(text)) {
            revisedPrompt = lastPrompt + "，" + editInstruction;
        }
        return Optional.of(new ImageGenerationIntent(revisedPrompt, false, requestedSize));
    }

    private boolean looksLikeImageRevision(String text) {
        return text.contains("改一下")
                || text.contains("修改一下")
                || text.contains("换成")
                || text.contains("改成")
                || text.contains("加上")
                || text.contains("去掉")
                || text.contains("背景换")
                || text.contains("背景改")
                || text.startsWith("把它")
                || text.startsWith("让它")
                || text.startsWith("给它")
                || text.startsWith("把这张图")
                || text.startsWith("让这张图")
                || text.startsWith("把上张图")
                || text.startsWith("让上张图");
    }

    private String normalizeEditInstruction(String text) {
        String result = text.trim();
        String[] removablePrefixes = {
                "帮我",
                "请",
                "把这张图片",
                "把这张图",
                "让这张图片",
                "让这张图",
                "把上张图片",
                "把上张图",
                "让上张图片",
                "让上张图",
                "把它",
                "让它",
                "给它",
                "它"
        };
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String prefix : removablePrefixes) {
                if (result.startsWith(prefix)) {
                    result = result.substring(prefix.length()).trim();
                    changed = true;
                }
            }
        }
        return result;
    }

    private boolean isOnlySizeInstruction(String text) {
        String normalized = text.replace(" ", "");
        return normalized.contains("格式改成16:9")
                || normalized.contains("比例改成16:9")
                || normalized.contains("尺寸改成16:9")
                || normalized.contains("改成16:9")
                || normalized.contains("格式改成9:16")
                || normalized.contains("比例改成9:16")
                || normalized.contains("尺寸改成9:16")
                || normalized.contains("改成9:16")
                || normalized.contains("格式改成1:1")
                || normalized.contains("比例改成1:1")
                || normalized.contains("尺寸改成1:1")
                || normalized.contains("改成1:1");
    }

    private Optional<String> detectRequestedSize(String text) {
        String normalized = text.replace(" ", "");
        if (normalized.contains("16:9") || normalized.contains("横版") || normalized.contains("横屏")) {
            return Optional.of("1280*720");
        }
        if (normalized.contains("9:16") || normalized.contains("竖版") || normalized.contains("竖屏")) {
            return Optional.of("720*1280");
        }
        if (normalized.contains("1:1") || normalized.contains("方图") || normalized.contains("正方形")) {
            return Optional.of("1024*1024");
        }
        return Optional.empty();
    }

    private boolean looksLikeNonImageGeneration(String text) {
        for (String hint : NON_IMAGE_HINTS) {
            if (text.contains(hint)) {
                return true;
            }
        }
        return false;
    }

    private String stripLeadingParticles(String prompt) {
        String result = prompt;
        while (result.startsWith("一张") || result.startsWith("一个") || result.startsWith("一下")) {
            result = result.substring(2).trim();
        }
        return result;
    }

    private String resolvePronoun(String userId, String prompt) {
        if (!StringUtils.hasText(userId) || !StringUtils.hasText(prompt)) {
            return prompt;
        }

        String subject = recentSubjects.get(userId);
        if (!StringUtils.hasText(subject)) {
            return prompt;
        }

        if (prompt.startsWith("她")) {
            return subject + prompt.substring(1);
        }
        if (prompt.startsWith("他")) {
            return subject + prompt.substring(1);
        }
        if (prompt.startsWith("它")) {
            return subject + prompt.substring(1);
        }
        return prompt;
    }

    private Optional<ImageGenerationIntent> remember(String userId, ImageGenerationIntent intent) {
        if (StringUtils.hasText(userId) && StringUtils.hasText(intent.prompt())) {
            recentPrompts.put(userId, intent.prompt());
            recentSubjects.put(userId, extractSubject(intent.prompt()));
        }
        return Optional.of(intent);
    }

    private String extractSubject(String prompt) {
        int index = firstPositiveIndex(
                prompt.indexOf("在"),
                prompt.indexOf("穿"),
                prompt.indexOf("戴"),
                prompt.indexOf("的照片"),
                prompt.indexOf("图片"),
                prompt.indexOf("照片")
        );
        if (index > 0) {
            return prompt.substring(0, index).trim();
        }
        return prompt.trim();
    }

    private int firstPositiveIndex(int... indexes) {
        int result = -1;
        for (int index : indexes) {
            if (index > 0 && (result < 0 || index < result)) {
                result = index;
            }
        }
        return result;
    }
}
