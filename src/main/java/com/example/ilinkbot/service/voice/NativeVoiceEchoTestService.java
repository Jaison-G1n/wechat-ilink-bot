package com.example.ilinkbot.service.voice;

import com.example.ilinkbot.model.voice.NativeVoiceCapability;
import com.example.ilinkbot.model.voice.VoiceDeliveryResult;
import com.example.ilinkbot.model.voice.VoiceReplyRequestContext;
import com.example.ilinkbot.service.wechat.WechatVoiceSendService;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.VoiceItem;
import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class NativeVoiceEchoTestService {

    public static final String START_COMMAND = "测试语音气泡";
    public static final String START_REPLY = "请发送一段3到5秒的微信语音，我会将它原样回传。发送后请回复“收到了”或“没收到”。";
    public static final String EXPIRED_REPLY = "语音气泡测试已过期，请重新发送“测试语音气泡”。";

    private final NativeVoiceTestContextStore contextStore;

    private final ILinkClient client;

    private final WechatVoiceSendService voiceSendService;

    public boolean isStartCommand(String text) {
        return START_COMMAND.equals(text == null ? "" : text.trim());
    }

    public String start(String userId) {
        contextStore.start(userId);
        log.info("原始语音回传测试已创建，userId={}", userId);
        return START_REPLY;
    }

    public Optional<String> recordConfirmation(String userId, String text) {
        Optional<NativeVoiceCapability> capability = contextStore.recordConfirmation(userId, text);
        return capability.map(value -> value == NativeVoiceCapability.SUPPORTED
                ? "已记录：原样回传语音可以显示。"
                : "已记录：原样回传语音未显示。");
    }

    public boolean hasActive(String userId) {
        return contextStore.active(userId).isPresent();
    }

    public VoiceDeliveryResult echoOriginalVoice(String userId, MessageItem item, String contextToken, String inboundMessageId) {
        if (!contextStore.consumeIfActive(userId)) {
            throw new IllegalStateException("native voice echo context expired");
        }
        if (item == null || item.getVoice_item() == null) {
            throw new IllegalArgumentException("voice item required");
        }

        VoiceItem voiceItem = item.getVoice_item();
        try {
            byte[] originalBytes = client.downloadVoiceFromMessageItem(item);
            if (originalBytes == null || originalBytes.length == 0) {
                throw new IOException("empty voice bytes");
            }
            VoiceReplyRequestContext requestContext = new VoiceReplyRequestContext(
                    userId,
                    contextToken,
                    "native voice echo",
                    Instant.now(),
                    inboundMessageId
            );
            return voiceSendService.echoNativeVoice(
                    requestContext,
                    originalBytes,
                    "echo.voice",
                    fallbackPositive(voiceItem.getPlaytime()),
                    fallbackPositive(voiceItem.getSample_rate()),
                    fallbackPositive(voiceItem.getEncode_type()),
                    fallbackPositive(voiceItem.getBits_per_sample()),
                    StringUtils.hasText(voiceItem.getText()) ? voiceItem.getText() : ""
            );
        } catch (IOException e) {
            log.error("原始语音下载失败，userId={}", userId, e);
            throw new IllegalStateException("native voice echo failed", e);
        }
    }

    private Integer fallbackPositive(Integer value) {
        return value == null || value <= 0 ? null : value;
    }
}
