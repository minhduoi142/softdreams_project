package com.Minh.backend.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Ánh xạ cấu hình từ application.yml (prefix: app.webhook):
 * - timestampToleranceSeconds: ngưỡng lệch thời gian tối đa (mặc định 300s) để chống Replay Attack.
 * - idempotencyTtlHours: thời gian sống tối thiểu của khóa trùng lặp trên Redis (mặc định 24h).
 * - idempotencyJitterSeconds: random jitter cộng thêm vào TTL để chống Cache Avalanche (mặc định 3600s).
 * - providers: secretKey riêng của từng cổng thanh toán (sepay, payos).
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.webhook")
public class WebhookProperties {

    private long timestampToleranceSeconds = 300L;

    private long idempotencyTtlHours = 24L;

    private long idempotencyJitterSeconds = 3600L;

    private Map<String, ProviderProperties> providers = new HashMap<>();

    public String getSecretKeyForProvider(String providerName) {
        if (providerName == null) {
            return null;
        }
        ProviderProperties props = providers.get(providerName.toLowerCase(Locale.ROOT));
        return props != null ? props.getSecretKey() : null;
    }

    @Getter
    @Setter
    public static class ProviderProperties {
        private String secretKey;
    }
}
