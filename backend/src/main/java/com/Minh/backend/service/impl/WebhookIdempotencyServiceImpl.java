package com.Minh.backend.service.impl;

import com.Minh.backend.config.WebhookProperties;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.service.WebhookIdempotencyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Idempotency Lớp 1 (Fast Gate) dùng Redis SETNX với TTL 24 giờ.
 * Mục đích: Chặn ngay lập tức phần lớn request bắn trùng ở tốc độ O(1) mà không cần chạm MySQL.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookIdempotencyServiceImpl implements WebhookIdempotencyService {

    private static final String KEY_PREFIX = "webhook:idemp:";

    private final StringRedisTemplate stringRedisTemplate;
    private final WebhookProperties webhookProperties;

    /**
     * Thử chiếm khóa SETNX cho cặp (provider, eventId).
     *
     * @return true nếu đây là request đầu tiên (hoặc Redis tạm mất kết nối -> nhường Lớp 2 MySQL xử lý);
     *         false nếu key đã tồn tại trong Redis (request trùng).
     */
    @Override
    public boolean acquireLock(PaymentProvider provider, String eventId) {
        String key = buildKey(provider, eventId);
        Duration ttl = Duration.ofHours(webhookProperties.getIdempotencyTtlHours());
        try {
            Boolean acquired = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", ttl);
            return Boolean.TRUE.equals(acquired);
        } catch (DataAccessException ex) {
            // Fallback an toàn sang Lớp 2 MySQL UNIQUE(provider, event_id) khi Redis tạm thời gián đoạn
            log.warn("Redis unavailable during idempotency check for key {}. Falling back to DB guard.", key, ex);
            return true;
        }
    }

    /**
     * Giải phóng khóa Redis nếu quá trình INSERT DB thất bại vì lỗi kỹ thuật (không phải lỗi trùng),
     * tránh việc event chưa lưu được vào DB nhưng bị Redis chặn nhầm ở lần retry tiếp theo.
     */
    @Override
    public void releaseLock(PaymentProvider provider, String eventId) {
        String key = buildKey(provider, eventId);
        try {
            stringRedisTemplate.delete(key);
        } catch (DataAccessException ex) {
            log.warn("Failed to release Redis idempotency key {}", key, ex);
        }
    }

    private String buildKey(PaymentProvider provider, String eventId) {
        return KEY_PREFIX + provider.name() + ":" + eventId.trim();
    }
}
