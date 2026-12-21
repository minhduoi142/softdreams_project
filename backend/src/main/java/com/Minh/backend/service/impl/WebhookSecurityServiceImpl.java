package com.Minh.backend.service.impl;

import com.Minh.backend.config.WebhookProperties;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.exception.WebhookAuthenticationException;
import com.Minh.backend.service.WebhookSecurityService;
import com.Minh.backend.util.HmacSignatureUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;

/**
 * Tầng bảo vệ đầu vào cho Webhook:
 * 1) Xác định cổng thanh toán hợp lệ.
 * 2) Chặn Replay Attack bằng cửa sổ thời gian X-Timestamp (+/- 300s).
 * 3) Xác thực toàn vẹn payload bằng HMAC-SHA256 (constant-time compare).
 */
@Service
@RequiredArgsConstructor
public class WebhookSecurityServiceImpl implements WebhookSecurityService {

    private final WebhookProperties webhookProperties;
    private final Clock clock;

    /**
     * Phải chạy TRƯỚC bước kiểm tra Redis/MySQL Idempotency để request giả mạo không làm rác cache/DB.
     */
    @Override
    public PaymentProvider validateAndAuthenticate(
            String providerParam,
            String eventId,
            String timestampHeader,
            String signatureHeader,
            String rawBody
    ) {
        // Bước 1: Chuẩn hóa provider (sepay / payos); sai -> 400 Bad Request
        PaymentProvider provider = PaymentProvider.fromString(providerParam);

        // Bước 2: Kiểm tra X-Event-Id dùng làm khóa chống trùng
        if (eventId == null || eventId.isBlank()) {
            throw new BusinessException("Missing required header: X-Event-Id", HttpStatus.BAD_REQUEST);
        }
        if (eventId.trim().length() > 128) {
            throw new BusinessException("X-Event-Id must not exceed 128 characters", HttpStatus.BAD_REQUEST);
        }

        // Bước 3: Chống Replay Attack — chặn request có X-Timestamp lệch quá 300s so với giờ UTC hiện tại
        long eventTimestamp = parseTimestampOrThrow(timestampHeader);
        long currentEpochSeconds = Instant.now(clock).getEpochSecond();
        long drift = Math.abs(currentEpochSeconds - eventTimestamp);
        if (drift > webhookProperties.getTimestampToleranceSeconds()) {
            throw new WebhookAuthenticationException("Webhook timestamp expired or outside tolerance window");
        }

        // Bước 4: Kiểm tra sự tồn tại của chữ ký và secretKey cấu hình cho provider
        if (signatureHeader == null || signatureHeader.isBlank()) {
            throw new WebhookAuthenticationException("Missing webhook signature");
        }

        String secretKey = webhookProperties.getSecretKeyForProvider(provider.name());
        if (secretKey == null || secretKey.isBlank()) {
            throw new WebhookAuthenticationException("Webhook secret is not configured for provider: " + provider);
        }

        // Bước 5: Tính HMAC-SHA256(timestamp + "." + rawBody) và so sánh constant-time bằng MessageDigest.isEqual
        String safeBody = rawBody == null ? "" : rawBody;
        boolean valid = HmacSignatureUtil.verifySignature(
                timestampHeader.trim(),
                safeBody,
                secretKey,
                signatureHeader
        );
        if (!valid) {
            throw new WebhookAuthenticationException("Invalid webhook signature");
        }

        return provider;
    }

    @Override
    public long parseTimestampOrThrow(String timestampHeader) {
        if (timestampHeader == null || timestampHeader.isBlank()) {
            throw new WebhookAuthenticationException("Missing webhook timestamp");
        }
        try {
            return Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException ex) {
            throw new WebhookAuthenticationException("Invalid webhook timestamp format");
        }
    }
}
