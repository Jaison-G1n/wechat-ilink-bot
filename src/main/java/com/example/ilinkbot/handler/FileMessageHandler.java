package com.example.ilinkbot.handler;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.example.ilinkbot.interaction.ProcessingKind;
import com.example.ilinkbot.router.TextMessageRouter;
import com.example.ilinkbot.router.TextRouteResult;
import com.example.ilinkbot.service.wechat.WechatInteractionService;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import com.github.wechat.ilink.sdk.core.model.VoiceItem;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;

import static reactor.netty.http.HttpConnectionLiveness.log;

@Component
public class FileMessageHandler {

    // 文档解析最大文本长度，防止超长token超限
    private static final int MAX_DOC_TEXT_LEN = 12000;

    private static final String BUSY_REPLY = "\u73b0\u5728\u8bed\u97f3\u4efb\u52a1\u6709\u70b9\u591a\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5\u4e00\u6b21\u3002";

    private final ILinkClient client;

    private final TextMessageRouter textMessageRouter;

    private final WechatInteractionService wechatInteractionService;

    @Autowired
    public FileMessageHandler(
            ILinkClient client,
            TextMessageRouter textMessageRouter,
            WechatInteractionService wechatInteractionService
    ) {
        this.client = client;
        this.textMessageRouter = textMessageRouter;
        this.wechatInteractionService = wechatInteractionService;
    }

    private static final ExecutorService AI_EXECUTOR = new ThreadPoolExecutor(
            4,
            8,
            30L,
            TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(100),
            Executors.defaultThreadFactory(),
            new ThreadPoolExecutor.DiscardOldestPolicy()
    );

    public String handle(String userId, MessageItem item) {
        return handle(userId, item, null, null);
    }

    public String handle(String userId, MessageItem item, String contextToken, String inboundMessageId) {
        AI_EXECUTOR.execute(() -> {
            try {
                wechatInteractionService.startTyping(userId);
                // 1.下载文件二进制
                byte[] fileBytes = client.downloadFileFromMessageItem(item);
                if (fileBytes == null || fileBytes.length == 0) {
                    wechatInteractionService.stopTyping(userId);
                    wechatInteractionService.sendText(userId, "文件下载失败，请重新上传");
                    return;
                }
                // 2.获取文件名
                JSONObject itemJson = getMessageItemRawJson(item);
                JSONObject fileObj = itemJson.getJSONObject("file_item");
                String fileName = fileObj.getString("file_name");
                if (fileName == null) fileName = "unknown.file";

                // 3.判断文件后缀，仅处理pdf/docx
                String lowerName = fileName.toLowerCase();
                if (!lowerName.endsWith(".pdf") && !lowerName.endsWith(".docx")) {
                    wechatInteractionService.stopTyping(userId);
                    wechatInteractionService.sendText(userId, "当前仅支持 .pdf / .docx 文档总结，其他格式暂不支持");
                    return;
                }

                // 4.提取文档纯文本
                String docContent = extractDocText(fileBytes, fileName);
                // System.out.println(docContent);//
                if (docContent.isBlank()) {
                    wechatInteractionService.stopTyping(userId);
                    wechatInteractionService.sendText(userId, "文档内未识别到有效文字内容，无法总结");
                    return;
                }

                // 超长截断
                if (docContent.length() > MAX_DOC_TEXT_LEN) {
                    docContent = docContent.substring(0, MAX_DOC_TEXT_LEN) + "\n【文档过长，已截取前半部分内容】";
                }

                // 5.拼接总结Prompt，调用已有文本对话模型
                String summaryPrompt = "请对下面这份文档内容做精炼总结，分点列出核心信息，语言简洁清晰：\n" + docContent;


                TextRouteResult result = textMessageRouter.route(userId, summaryPrompt);

                wechatInteractionService.stopTyping(userId);
                wechatInteractionService.sendText(userId, "📄文档总结结果：\n" + result.reply());
                return;
            } catch (Exception e) {
                log.warn("Audio task queue is full userId={}", userId);
                wechatInteractionService.sendText(userId, BUSY_REPLY);
                return;
            }
        });
       return "正在解析文件中";
    }

    private static String extractDocText(byte[] fileBytes, String fileName) throws IOException {
        String lowerName = fileName.toLowerCase();
        ByteArrayInputStream bis = new ByteArrayInputStream(fileBytes);
        StringBuilder textSb = new StringBuilder();

        if (lowerName.endsWith(".pdf")) {
            // PDF解析
            try (PDDocument document = PDDocument.load(bis)) {
                PDFTextStripper stripper = new PDFTextStripper();
                textSb.append(stripper.getText(document));
            }
        } else if (lowerName.endsWith(".docx")) {
            // docx解析
            try (XWPFDocument document = new XWPFDocument(bis)) {
                List<XWPFParagraph> paragraphs = document.getParagraphs();
                for (XWPFParagraph para : paragraphs) {
                    String paraText = para.getText().trim();
                    if (!paraText.isBlank()) {
                        textSb.append(paraText).append("\n");
                    }
                }
            }
        }
        bis.close();
        return textSb.toString().trim();
    }

    private static JSONObject getMessageItemRawJson(MessageItem item) {
        try {
            String jsonStr = JSON.toJSONString(item);
            return JSON.parseObject(jsonStr);
        } catch (Exception e) {
            System.err.println("序列化MessageItem获取JSON失败：" + e.getMessage());
            return null;
        }
    }
}
