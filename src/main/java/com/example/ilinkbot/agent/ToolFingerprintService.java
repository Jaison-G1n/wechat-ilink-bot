package com.example.ilinkbot.agent;

import com.example.ilinkbot.config.AgentStepCacheProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 指纹：HMAC-SHA256(userId + toolName + toolVersion + canonicalArguments + dataVersion)。 */
@Component
@RequiredArgsConstructor
public class ToolFingerprintService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final AgentStepCacheProperties properties;

    public String fingerprint(Long userId, String toolName, String toolVersion,
            String canonicalArguments, String dataVersion) {
        String payload = (userId == null ? "" : userId) + "|" + toolName + "|" + toolVersion + "|"
                + canonicalArguments + "|" + (dataVersion == null ? "" : dataVersion);
        return hmacSha256(payload, properties.getHmacKey());
    }

    public String contentHash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(
                    digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            return String.valueOf((value == null ? "" : value).hashCode());
        }
    }

    private String hmacSha256(String data, String key) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            return java.util.HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", exception);
        }
    }
}
