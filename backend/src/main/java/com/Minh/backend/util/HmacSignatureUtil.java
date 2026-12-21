package com.Minh.backend.util;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Tiện ích thuần túy (stateless) tạo và xác thực chữ ký HMAC-SHA256 cho Webhook.
 */
public final class HmacSignatureUtil {

    private static final String HMAC_SHA256 = "HmacSHA256";

    private HmacSignatureUtil() {
    }

    /**
     * Tính chữ ký hex lowercase theo công thức: HMAC_SHA256("{timestamp}.{rawBody}", secretKey).
     */
    public static String computeSignatureHex(String timestamp, String rawBody, String secretKey) {
        if (timestamp == null || rawBody == null || secretKey == null || secretKey.isBlank()) {
            throw new IllegalArgumentException("Timestamp, rawBody, and secretKey must not be null or blank");
        }
        String payload = timestamp + "." + rawBody;
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            SecretKeySpec secretKeySpec = new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), HMAC_SHA256);
            mac.init(secretKeySpec);
            byte[] hmacBytes = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hmacBytes);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", ex);
        }
    }

    /**
     * So sánh constant-time bằng MessageDigest.isEqual() để chống Timing Attack.
     */
    public static boolean verifySignature(
            String timestamp,
            String rawBody,
            String secretKey,
            String providedSignature
    ) {
        if (providedSignature == null || providedSignature.isBlank()) {
            return false;
        }
        String expectedHex = computeSignatureHex(timestamp, rawBody, secretKey);
        String normalizedProvided = providedSignature.trim().toLowerCase(Locale.ROOT);
        return MessageDigest.isEqual(
                expectedHex.getBytes(StandardCharsets.UTF_8),
                normalizedProvided.getBytes(StandardCharsets.UTF_8)
        );
    }
}
