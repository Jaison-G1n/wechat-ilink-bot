package com.example.ilinkbot.client.nutrition;

import com.example.ilinkbot.config.NutritionProperties;
import com.example.ilinkbot.exception.TianapiNutritionException;
import com.example.ilinkbot.model.nutrition.FoodNutrition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** 通过表单 POST 调用天聚数行营养成分表，避免 API Key 出现在 URL 中。 */
@Slf4j
@Component
public class TianapiNutritionClient {

    private final NutritionProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    /** 使用统一配置创建带连接超时的 HTTP 客户端。 */
    public TianapiNutritionClient(NutritionProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** 按食材名称查询候选营养数据；每项数值均以每 100 克可食部分为基准。 */
    public List<FoodNutrition> searchFood(String foodName) {
        HttpRequest request = buildRequest(foodName);
        long startedAt = System.nanoTime();
        try {
            log.info("流程=营养工具 步骤=请求天聚营养接口");
            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            log.info("流程=营养工具 步骤=天聚营养接口响应 status={} 耗时={}ms",
                    response.statusCode(), elapsedMillis(startedAt));
            if (response.statusCode() == 429) {
                throw failure("NUTRITION_API_RATE_LIMITED", "营养接口调用频率超限");
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw failure("NUTRITION_API_ERROR", "营养接口返回 HTTP 错误");
            }
            return parseResponse(response.body());
        } catch (HttpTimeoutException exception) {
            throw new TianapiNutritionException("NUTRITION_API_TIMEOUT", "营养接口请求超时", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new TianapiNutritionException("NUTRITION_API_ERROR", "营养接口请求被中断", exception);
        } catch (IOException exception) {
            throw new TianapiNutritionException("NUTRITION_API_ERROR", "营养接口网络请求失败", exception);
        }
    }

    /** 构造不在 URL 中携带密钥的表单请求。 */
    private HttpRequest buildRequest(String foodName) {
        try {
            String body = "key=" + encode(properties.getApiKey())
                    + "&mode=0&word=" + encode(foodName)
                    + "&num=20&page=1";
            return HttpRequest.newBuilder()
                    .uri(URI.create(properties.normalizedBaseUrl() + "/nutrient/index"))
                    .timeout(properties.getTimeout())
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException exception) {
            throw new TianapiNutritionException(
                    "NUTRITION_CONFIGURATION_ERROR",
                    "天聚营养接口地址配置无效",
                    exception
            );
        }
    }

    /** 校验业务状态码并解析新域名 result.list 返回结构。 */
    private List<FoodNutrition> parseResponse(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            int code = root.path("code").asInt(-1);
            if (code == 250) {
                return List.of();
            }
            if (code != 200) {
                throw mapBusinessFailure(code);
            }
            JsonNode result = root.path("result");
            JsonNode values = result.path("list");
            if (!values.isArray() && result.isArray()) {
                values = result;
            }
            if (!values.isArray() && result.isObject() && result.has("name")) {
                values = objectMapper.createArrayNode().add(result);
            }
            if (!values.isArray()) {
                throw failure("NUTRITION_API_ERROR", "营养接口响应结构无效");
            }
            List<FoodNutrition> foods = new ArrayList<>();
            values.forEach(value -> foods.add(new FoodNutrition(
                    value.path("name").asText(""),
                    value.path("type").asText(""),
                    decimal(value, "rl"),
                    decimal(value, "dbz"),
                    decimal(value, "zf"),
                    decimal(value, "shhf"),
                    decimal(value, "ssxw")
            )));
            return List.copyOf(foods);
        } catch (TianapiNutritionException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new TianapiNutritionException(
                    "NUTRITION_API_ERROR",
                    "营养接口响应解析失败",
                    exception
            );
        }
    }

    /** 将天聚业务错误码映射为稳定的项目错误码。 */
    private TianapiNutritionException mapBusinessFailure(int code) {
        return switch (code) {
            case 130 -> failure("NUTRITION_API_RATE_LIMITED", "营养接口调用频率超限");
            case 150 -> failure("NUTRITION_API_QUOTA_EXHAUSTED", "营养接口可用次数不足");
            case 140, 160, 190, 230, 240 -> failure("NUTRITION_API_AUTH_ERROR", "营养接口密钥无效或未开通权限");
            default -> failure("NUTRITION_API_ERROR", "营养接口返回业务错误");
        };
    }

    /** 安全读取可能为数字或字符串的营养值。 */
    private BigDecimal decimal(JsonNode value, String field) {
        String raw = value.path(field).asText("0").trim();
        try {
            return raw.isEmpty() ? BigDecimal.ZERO : new BigDecimal(raw);
        } catch (NumberFormatException exception) {
            throw failure("NUTRITION_API_ERROR", "营养接口返回了无效数值");
        }
    }

    /** 对表单参数执行 UTF-8 URL 编码。 */
    private String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    /** 创建不包含密钥和用户食材信息的安全异常。 */
    private TianapiNutritionException failure(String code, String message) {
        return new TianapiNutritionException(code, message);
    }

    /** 计算 HTTP 调用耗时。 */
    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }
}
