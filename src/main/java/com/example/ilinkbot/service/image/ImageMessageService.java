package com.example.ilinkbot.service.image;

import com.example.ilinkbot.model.image.ImageDownloadResult;
import com.example.ilinkbot.model.image.ImagePayload;
import com.github.wechat.ilink.sdk.ILinkClient;
import com.github.wechat.ilink.sdk.core.exception.ILinkException;
import com.github.wechat.ilink.sdk.core.model.MessageItem;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ImageMessageService {

    private static final String FORMAT_UNKNOWN = "unknown";

    private final ILinkClient client;

    @Value("${ilink.image.max-size-bytes}")
    private long maxSizeBytes;

    public ImageDownloadResult downloadAndInspect(String userId, MessageItem item) {
        if (item == null || item.getImage_item() == null) {
            return failed("图片消息为空");
        }

        byte[] imageBytes;
        try {
            imageBytes = client.downloadImageFromMessageItem(item);
        } catch (ILinkException e) {
            log.error("图片处理失败，userId={}", userId, e);
            return failed("图片下载失败");
        } catch (IOException e) {
            log.error("图片处理失败，userId={}", userId, e);
            return failed("图片下载失败");
        } catch (RuntimeException e) {
            log.error("图片处理失败，userId={}", userId, e);
            return failed("图片下载失败");
        }

        if (imageBytes == null || imageBytes.length == 0) {
            log.warn("图片下载失败，userId={}", userId);
            return failed("图片内容为空");
        }

        long size = imageBytes.length;
        if (size > maxSizeBytes) {
            log.warn("图片大小超过限制，userId={}，size={} bytes，maxSize={} bytes", userId, size, maxSizeBytes);
            return new ImageDownloadResult(false, FORMAT_UNKNOWN, 0, 0, size, "图片大小超过限制");
        }

        try {
            BufferedImage image = readImage(imageBytes);
            if (image == null) {
                log.warn("图片下载失败，userId={}", userId);
                return failed("图片格式无法识别");
            }

            String format = normalizeFormat(detectFormat(imageBytes));
            String mimeType = toMimeType(format);
            if (mimeType == null) {
                log.warn("图片格式不支持，userId={}，format={}", userId, format);
                return failed("图片格式无法识别");
            }

            ImagePayload payload = new ImagePayload(
                    imageBytes,
                    format,
                    mimeType,
                    image.getWidth(),
                    image.getHeight(),
                    size
            );
            ImageDownloadResult result = new ImageDownloadResult(
                    true,
                    format,
                    image.getWidth(),
                    image.getHeight(),
                    size,
                    "图片下载成功",
                    payload
            );
            log.info(
                    "图片下载成功，userId={}，format={}，size={} bytes，width={}，height={}",
                    userId,
                    result.format(),
                    result.size(),
                    result.width(),
                    result.height()
            );
            return result;
        } catch (IOException e) {
            log.error("图片处理失败，userId={}", userId, e);
            return failed("图片解析失败");
        }
    }

    private BufferedImage readImage(byte[] imageBytes) throws IOException {
        try (ByteArrayInputStream input = new ByteArrayInputStream(imageBytes)) {
            return ImageIO.read(input);
        }
    }

    private String detectFormat(byte[] imageBytes) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(imageBytes))) {
            if (input == null) {
                return FORMAT_UNKNOWN;
            }

            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return FORMAT_UNKNOWN;
            }

            return readers.next().getFormatName();
        }
    }

    private String normalizeFormat(String format) {
        if (format == null) {
            return FORMAT_UNKNOWN;
        }

        String normalized = format.trim().toLowerCase();
        if ("jpeg".equals(normalized)) {
            return "jpg";
        }
        return normalized;
    }

    private String toMimeType(String format) {
        return switch (format) {
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            default -> null;
        };
    }

    private ImageDownloadResult failed(String message) {
        return new ImageDownloadResult(false, FORMAT_UNKNOWN, 0, 0, 0, message);
    }
}
