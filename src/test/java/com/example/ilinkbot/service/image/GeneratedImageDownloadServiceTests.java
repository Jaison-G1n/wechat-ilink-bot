package com.example.ilinkbot.service.image;

import com.example.ilinkbot.service.wechat.WechatImageSendService;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.ImageGenerationModelProperties;
import com.example.ilinkbot.model.image.generation.GeneratedImageResult;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ImageGenerationServiceDownloadTests {

    private final ImageGenerationService service = new ImageGenerationService(
            org.mockito.Mockito.mock(com.example.ilinkbot.client.ImageGenerationModelClient.class),
            org.mockito.Mockito.mock(WechatImageSendService.class),
            new ImageGenerationModelProperties()
    );

    @Test
    void downloadsValidPng() throws Exception {
        byte[] png = pngBytes(12, 8);
        try (ImageServer server = ImageServer.start(200, png, "image/png")) {
            GeneratedImageResult result = service.downloadGeneratedImage(server.imageUrl(), properties(1024));

            assertThat(result.success()).isTrue();
            assertThat(result.image().bytes()).isEqualTo(png);
            assertThat(result.image().format()).isEqualTo("png");
            assertThat(result.image().mimeType()).isEqualTo("image/png");
            assertThat(result.image().width()).isEqualTo(12);
            assertThat(result.image().height()).isEqualTo(8);
        }
    }

    @Test
    void rejectsNonImageContent() throws Exception {
        try (ImageServer server = ImageServer.start(200, "not image".getBytes(), "text/plain")) {
            GeneratedImageResult result = service.downloadGeneratedImage(server.imageUrl(), properties(1024));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo(ImageGenerationService.ERROR_INVALID_IMAGE);
        }
    }

    @Test
    void stopsWhenDownloadExceedsLimit() throws Exception {
        byte[] png = pngBytes(12, 8);
        try (ImageServer server = ImageServer.start(200, png, "image/png")) {
            GeneratedImageResult result = service.downloadGeneratedImage(server.imageUrl(), properties(png.length - 1L));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo(ImageGenerationService.ERROR_TOO_LARGE);
        }
    }

    private ImageGenerationModelProperties properties(long maxBytes) {
        ImageGenerationModelProperties properties = new ImageGenerationModelProperties();
        properties.setConnectTimeout(Duration.ofSeconds(1));
        properties.setDownloadTimeout(Duration.ofSeconds(1));
        properties.setMaxDownloadSizeBytes(maxBytes);
        return properties;
    }

    private byte[] pngBytes(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    private static final class ImageServer implements AutoCloseable {

        private final HttpServer server;

        private ImageServer(HttpServer server) {
            this.server = server;
        }

        static ImageServer start(int status, byte[] body, String contentType) throws IOException {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            httpServer.createContext("/generated.png", exchange -> write(exchange, status, body, contentType));
            httpServer.start();
            return new ImageServer(httpServer);
        }

        String imageUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/generated.png";
        }

        private static void write(HttpExchange exchange, int status, byte[] body, String contentType) throws IOException {
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
