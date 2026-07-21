package com.example.ilinkbot.config;

import com.example.ilinkbot.interaction.ProcessingKind;
import java.util.EnumMap;
import java.util.Map;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "wechat.interaction")
public class WechatInteractionProperties {

    private boolean typingEnabled = true;

    private boolean processingNoticesEnabled = true;

    private Map<ProcessingKind, String> notices = defaultNotices();

    public String noticeFor(ProcessingKind kind) {
        return notices.getOrDefault(kind, "");
    }

    private Map<ProcessingKind, String> defaultNotices() {
        Map<ProcessingKind, String> defaults = new EnumMap<>(ProcessingKind.class);
        defaults.put(ProcessingKind.IMAGE_GENERATION, "\u6b63\u5728\u751f\u56fe\u4e2d\uff0c\u8bf7\u7a0d\u7b49\u4e00\u4e0b\u3002");
        defaults.put(ProcessingKind.IMAGE_UNDERSTANDING, "\u6b63\u5728\u770b\u56fe\u4e2d\uff0c\u8bf7\u7a0d\u7b49\u4e00\u4e0b\u3002");
        defaults.put(ProcessingKind.AUDIO_UNDERSTANDING, "\u6b63\u5728\u542c\u8bed\u97f3\u4e2d\uff0c\u8bf7\u7a0d\u7b49\u4e00\u4e0b\u3002");
        defaults.put(ProcessingKind.VOICE_REPLY, "\u6b63\u5728\u751f\u6210\u8bed\u97f3\u4e2d\uff0c\u8bf7\u7a0d\u7b49\u4e00\u4e0b\u3002");
        defaults.put(ProcessingKind.FILE_REPLY, "\u6b63\u5728\u51c6\u5907\u6587\u4ef6\u4e2d\uff0c\u8bf7\u7a0d\u7b49\u4e00\u4e0b\u3002");
        return defaults;
    }
}
