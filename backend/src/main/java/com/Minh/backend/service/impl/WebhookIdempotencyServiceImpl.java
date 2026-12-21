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
import java.util.concurrent.ThreadLocalRandom;

/**
 * Idempotency Lớp 1 (Fast Gate) dùng Redis SETNX với TTL 24 giờ + Random Jitter
 * (mặc định 0..3600s).
 * Mục đích: Chặn ngay lập tức phần lớn request bắn trùng ở tốc độ O(1) mà không
 * cần chạm MySQL,
 * đồng thời rải đều thời điểm hết hạn key để tránh Cache Avalanche (tuyết lở).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookIdempotencyServiceImpl implements WebhookIdempotencyService {

    private static final String KEY_PREFIX = "webhook:idemp:";
    private static final long SECONDS_PER_HOUR = 3600L;

    private final StringRedisTemplate stringRedisTemplate;
    private final WebhookProperties webhookProperties;

    /**
     * Thử chiếm khóa SETNX cho cặp (provider, eventId).
     *
     * @return true nếu đây là request đầu tiên (hoặc Redis tạm mất kết nối ->
     *         nhường Lớp 2 MySQL xử lý);
     *         false nếu key đã tồn tại trong Redis (request trùng).
     */
    @Override
    public boolean acquireLock(PaymentProvider provider, String eventId) {
        String key = buildKey(provider, eventId);
        Duration ttl = resolveLockTtl();
        try {
            Boolean acquired = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", ttl);
            return Boolean.TRUE.equals(acquired);
        } catch (DataAccessException ex) {
            // Fallback an toàn sang Lớp 2 MySQL UNIQUE(provider, event_id) khi Redis tạm
            // thời gián đoạn
            log.warn("Redis unavailable during idempotency check for key {}. Falling back to DB guard.", key, ex);
            return true;
        }
    }

    /**
     * Giải phóng khóa Redis nếu quá trình INSERT DB thất bại vì lỗi kỹ thuật (không
     * phải lỗi trùng),
     * tránh việc event chưa lưu được vào DB nhưng bị Redis chặn nhầm ở lần retry
     * tiếp theo.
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

    /**
     * Cộng thêm random jitter không âm vào TTL gốc để bảo toàn SLA tối thiểu 24h và
     * chống hết hạn đồng loạt.
     */
    Duration resolveLockTtl() {
        long baseSeconds = Math.max(1L, webhookProperties.getIdempotencyTtlHours() * SECONDS_PER_HOUR);
        long maxJitterSeconds = webhookProperties.getIdempotencyJitterSeconds();
        if (maxJitterSeconds <= 0L) {
            return Duration.ofSeconds(baseSeconds);
        }
        long jitterOffset = ThreadLocalRandom.current().nextLong(0L, maxJitterSeconds + 1L);
        return Duration.ofSeconds(baseSeconds + jitterOffset);
    }

    private String buildKey(PaymentProvider provider, String eventId) {
        return KEY_PREFIX + provider.name() + ":" + eventId.trim();
    }
}
