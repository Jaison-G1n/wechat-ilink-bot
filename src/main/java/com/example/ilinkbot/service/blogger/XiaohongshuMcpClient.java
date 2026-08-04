package com.example.ilinkbot.service.blogger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.example.ilinkbot.config.XiaohongshuMcpProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Calls the stateless Streamable HTTP endpoint exposed by xiaohongshu-mcp. */
@Service
public class XiaohongshuMcpClient {

    private final XiaohongshuMcpProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public XiaohongshuMcpClient(XiaohongshuMcpProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(properties.getRequestTimeout()).build();
    }

    public String publishContent(String toolName, ObjectNode arguments) {
        return callTool(toolName, arguments);
    }

    /** 通用 MCP tools/call 调用，返回工具输出的文本结果。 */
    public String callTool(String toolName, ObjectNode arguments) {
        JsonNode root = callRaw(toolName, arguments);
        try {
            return extractToolText(root);
        } catch (IOException exception) {
            throw new IllegalStateException("XHS_MCP_INVALID_RESPONSE", exception);
        }
    }

    private JsonNode callRaw(String toolName, ObjectNode arguments) {
        ObjectNode requestBody = objectMapper.createObjectNode();
        requestBody.put("jsonrpc", "2.0");
        requestBody.put("id", UUID.randomUUID().toString());
        requestBody.put("method", "tools/call");
        ObjectNode params = requestBody.putObject("params");
        params.put("name", toolName);
        params.set("arguments", arguments);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(properties.getUrl()))
                    .timeout(properties.getRequestTimeout())
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json, text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(requestBody)))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("XHS_MCP_HTTP_" + response.statusCode());
            }
            return objectMapper.readTree(response.body());
        } catch (HttpTimeoutException exception) {
            throw new IllegalStateException("XHS_MCP_TIMEOUT", exception);
        } catch (IOException exception) {
            throw new IllegalStateException("XHS_MCP_NETWORK_ERROR", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("XHS_MCP_INTERRUPTED", exception);
        }
    }

    /** 获取当前登录用户主页（含笔记列表与各笔记互动数据），返回 JSON 文本。 */
    public String getMyProfile() {
        return callTool("get_my_profile", objectMapper.createObjectNode());
    }

    /** 获取单篇笔记详情（含准确互动数据），返回 JSON 文本。 */
    public String getFeedDetail(String feedId, String xsecToken) {
        ObjectNode arguments = objectMapper.createObjectNode();
        arguments.put("feed_id", feedId);
        arguments.put("xsec_token", xsecToken == null ? "" : xsecToken);
        return callTool("get_feed_detail", arguments);
    }

    /** 检查当前小红书账号是否已登录。 */
    public boolean checkLoginStatus() {
        String text = callTool("check_login_status", objectMapper.createObjectNode());
        return text != null && text.contains("已登录");
    }

    /** 获取小红书登录二维码：未登录时返回 Base64 PNG；已登录时 loggedIn=true。 */
    public LoginQrcodeResult getLoginQrcode() {
        JsonNode root = callRaw("get_login_qrcode", objectMapper.createObjectNode());
        if (root.hasNonNull("error")) {
            throw new IllegalStateException("XHS_MCP_PROTOCOL_ERROR:" + root.path("error").path("message").asText());
        }
        JsonNode result = root.path("result");
        if (result.path("isError").asBoolean()) {
            throw new IllegalStateException("XHS_MCP_TOOL_ERROR:" + collectText(result.path("content")));
        }
        String text = collectText(result.path("content"));
        String imageData = "";
        JsonNode content = result.path("content");
        if (content instanceof ArrayNode array) {
            for (JsonNode item : array) {
                if ("image".equals(item.path("type").asText("")) && item.hasNonNull("data")) {
                    imageData = item.path("data").asText("");
                    break;
                }
            }
        }
        boolean loggedIn = text.contains("已处于登录状态") || text.contains("已登录");
        return new LoginQrcodeResult(loggedIn, text, imageData);
    }

    private String extractToolText(JsonNode root) throws IOException {
        if (root.hasNonNull("error")) {
            throw new IllegalStateException("XHS_MCP_PROTOCOL_ERROR:" + root.path("error").path("message").asText());
        }
        JsonNode result = root.path("result");
        if (result.path("isError").asBoolean()) {
            throw new IllegalStateException("XHS_MCP_TOOL_ERROR:" + collectText(result.path("content")));
        }
        String text = collectText(result.path("content"));
        if (text.isBlank()) throw new IllegalStateException("XHS_MCP_EMPTY_RESULT");
        return text;
    }

    private String collectText(JsonNode content) {
        if (!(content instanceof ArrayNode array)) return "";
        StringBuilder result = new StringBuilder();
        for (JsonNode item : array) {
            if ("text".equals(item.path("type").asText()) && item.hasNonNull("text")) {
                if (!result.isEmpty()) result.append('\n');
                result.append(item.path("text").asText());
            }
        }
        return result.toString();
    }

    public record LoginQrcodeResult(boolean loggedIn, String message, String base64Image) {
    }
}
