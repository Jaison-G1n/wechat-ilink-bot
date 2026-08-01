package com.example.ilinkbot.service.grocery;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.model.grocery.GroceryPriceQuote;
import com.example.ilinkbot.model.grocery.GroceryPriceQuote.PriceSource;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 使用普通对话模型估算缺失价格；该客户端不注册工具，避免递归调用 GroceryTool。 */
@Slf4j
@Service
public class LlmGroceryPriceEstimator implements GroceryPriceEstimator {

    private static final String SYSTEM_PROMPT = """
            你是中国家庭采购价格估算器。根据常见零售市场价格估算食材单价，不要声称查询了实时网络。
            你必须先完成单位换算，再输出统一计价单位：
            1. 质量类食材的 unitPrice 必须是人民币元/千克，baseUnit 必须严格输出“千克”。
            2. 如果掌握的是元/斤，unitPrice 乘以2；元/500克乘以2；元/100克乘以10；元/克乘以1000。
            3. 计数类食材的 unitPrice 必须是人民币元/个，baseUnit 必须严格输出“个”。
            4. unitPrice 只能返回一个大于0的数字，不能返回价格范围、货币符号或单位文字。
            5. confidence 只能输出 MEDIUM 或 LOW。
            只返回可映射到指定结构的数据，不要添加解释。
            """;

    private final ChatClient priceChatClient;
    private final LargeLanguageModelProperties properties;

    public LlmGroceryPriceEstimator(ChatModel chatModel, LargeLanguageModelProperties properties) {
        this.priceChatClient = ChatClient.builder(chatModel).defaultSystem(SYSTEM_PROMPT).build();
        this.properties = properties;
    }

    /** 请求模型估价，并将模型可能返回的常见计价单位转换为千克或个。 */
    @Override
    public Optional<GroceryPriceQuote> estimate(String ingredientName, String requestedUnit) {
        if (!StringUtils.hasText(ingredientName) || !StringUtils.hasText(requestedUnit)) {
            return Optional.empty();
        }
        long startedAt = System.nanoTime();
        try {
            String expectedBaseUnit = expectedBaseUnit(requestedUnit);
            log.info("流程=采购工具 步骤=请求模型估算单价 模型={} 食材={} 采购单位={} 目标计价单位={}",
                    properties.getModel(), ingredientName, requestedUnit, expectedBaseUnit);
            ModelPriceResponse response = priceChatClient.prompt()
                    .user("食材名称：" + ingredientName
                            + "\n采购单位：" + requestedUnit
                            + "\n请将单价统一换算为：元/" + expectedBaseUnit
                            + "\n液体食材必须按体积估价：baseUnit 使用“升”，不能把毫升当作克。")
                    .call()
                    .entity(ModelPriceResponse.class);

            Optional<GroceryPriceQuote> normalized = normalizeResponse(response, requestedUnit);
            if (normalized.isEmpty()) {
                log.warn("流程=采购工具 步骤=模型估价结果无效 模型={} 食材={} unitPrice={} baseUnit={} confidence={} 耗时={}ms",
                        properties.getModel(), ingredientName,
                        response == null ? null : response.unitPrice(),
                        response == null ? null : response.baseUnit(),
                        response == null ? null : response.confidence(),
                        elapsedMillis(startedAt));
                return Optional.empty();
            }

            GroceryPriceQuote quote = normalized.get();
            log.info("流程=采购工具 步骤=模型估算单价完成 模型={} 食材={} 单价={} 计价单位={} 可信度={} 耗时={}ms",
                    properties.getModel(), ingredientName, quote.unitPrice(), quote.baseUnit(),
                    quote.confidence(), elapsedMillis(startedAt));
            return normalized;
        } catch (RuntimeException e) {
            log.warn("流程=采购工具 步骤=模型估算单价失败 模型={} 食材={} 原因={}",
                    properties.getModel(), ingredientName, e.getMessage());
            log.debug("模型估算食材单价异常详情", e);
            return Optional.empty();
        }
    }

    /** 标准化模型单价，兼容公斤、斤、克以及常见带“元/”的写法。 */
    static Optional<GroceryPriceQuote> normalizeResponse(ModelPriceResponse response, String requestedUnit) {
        if (response == null || response.unitPrice() == null || response.unitPrice().signum() <= 0
                || !StringUtils.hasText(response.baseUnit())) {
            return Optional.empty();
        }
        UnitConversion conversion = unitConversion(response.baseUnit());
        if (conversion == null) {
            return Optional.empty();
        }
        if (requestedUnitType(requestedUnit) != conversion.unitType()) {
            return Optional.empty();
        }
        String confidence = "MEDIUM".equalsIgnoreCase(response.confidence()) ? "MEDIUM" : "LOW";
        return Optional.of(new GroceryPriceQuote(
                response.unitPrice().multiply(conversion.priceMultiplier()),
                conversion.standardUnit(),
                PriceSource.MODEL_ESTIMATE,
                confidence
        ));
    }

    /** 返回将“每原单位价格”转换成“每标准单位价格”所需的倍数。 */
    private static UnitConversion unitConversion(String rawUnit) {
        String unit = normalizeRawUnit(rawUnit);
        return switch (unit) {
            case "千克", "公斤", "kg" -> new UnitConversion("千克", BigDecimal.ONE, UnitType.MASS);
            case "斤", "500克", "500g" -> new UnitConversion("千克", new BigDecimal("2"), UnitType.MASS);
            case "100克", "100g" -> new UnitConversion("千克", new BigDecimal("10"), UnitType.MASS);
            case "克", "g" -> new UnitConversion("千克", new BigDecimal("1000"), UnitType.MASS);
            case "升", "l" -> new UnitConversion("升", BigDecimal.ONE, UnitType.VOLUME);
            case "毫升", "ml" -> new UnitConversion("升", new BigDecimal("1000"), UnitType.VOLUME);
            case "100毫升", "100ml" -> new UnitConversion("升", new BigDecimal("10"), UnitType.VOLUME);
            case "个", "只", "枚", "颗" -> new UnitConversion("个", BigDecimal.ONE, UnitType.COUNT);
            default -> null;
        };
    }

    private static String expectedBaseUnit(String requestedUnit) {
        return switch (requestedUnitType(requestedUnit)) {
            case COUNT -> "个";
            case VOLUME -> "升";
            case MASS -> "千克";
        };
    }

    private static UnitType requestedUnitType(String unit) {
        if (isCountUnit(unit)) return UnitType.COUNT;
        String normalized = unit == null ? "" : unit.trim().toLowerCase(Locale.ROOT);
        if ("ml".equals(normalized) || "毫升".equals(normalized)
                || "l".equals(normalized) || "升".equals(normalized)) {
            return UnitType.VOLUME;
        }
        return UnitType.MASS;
    }

    /** 去掉“元/”“每”等计价修饰，只保留单位主体。 */
    private static String normalizeRawUnit(String rawUnit) {
        return rawUnit.trim()
                .toLowerCase(Locale.ROOT)
                .replace("人民币", "")
                .replace("元", "")
                .replace("/", "")
                .replace("每", "")
                .replace(" ", "");
    }

    private static boolean isCountUnit(String unit) {
        if (!StringUtils.hasText(unit)) {
            return false;
        }
        String normalized = unit.trim().toLowerCase(Locale.ROOT);
        return "个".equals(normalized) || "只".equals(normalized)
                || "枚".equals(normalized) || "颗".equals(normalized);
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    /** Spring AI 将模型的结构化输出映射到该记录。 */
    public record ModelPriceResponse(BigDecimal unitPrice, String baseUnit, String confidence) {
    }

    private enum UnitType { MASS, VOLUME, COUNT }

    private record UnitConversion(String standardUnit, BigDecimal priceMultiplier, UnitType unitType) {}
}
