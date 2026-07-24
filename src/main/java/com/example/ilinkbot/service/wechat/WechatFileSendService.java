package com.example.ilinkbot.service.wechat;

import com.example.ilinkbot.db.service.ChatMessagePersistenceService;
import com.example.ilinkbot.db.service.MediaMetadataPersistenceService;
import com.example.ilinkbot.model.file.GeneratedFile;
import com.example.ilinkbot.storage.StoredMedia;
import com.github.wechat.ilink.sdk.ILinkClient;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 通过 iLink SDK 发送生成文件，并保存出站消息及文件元数据。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WechatFileSendService {
    private final ILinkClient client;
    private final ChatMessagePersistenceService chatMessagePersistenceService;
    private final MediaMetadataPersistenceService mediaMetadataPersistenceService;

    public void send(String userId, GeneratedFile file, StoredMedia stored) throws IOException {
        client.sendFile(userId, file.bytes(), file.fileName(), "文件已生成");
        var message = chatMessagePersistenceService.saveOutboundText(userId, "[已生成文件] " + file.fileName());
        mediaMetadataPersistenceService.saveStoredFile(message.id(), stored, file.fileName());
        log.info("流程=文件生成 步骤=文件发送完成 userId={} 文件名={} 格式={} 字节数={}",
                userId, file.fileName(), file.format(), file.bytes().length);
    }
}
