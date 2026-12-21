package com.Minh.backend.service.impl;

import com.Minh.backend.service.TokenRevocationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Quản lý danh sách thu hồi Access Token (Redis Blacklist theo jti) với TTL bằng đúng thời gian sống còn lại.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TokenRevocationServiceImpl implements TokenRevocationService {

    private static final String BLACKLIST_PREFIX = "auth:blacklist:";

    private final StringRedisTemplate stringRedisTemplate;
    private final Clock clock;

    @Override
    public void blacklistAccessToken(String jti, Instant expiresAt) {
        if (jti == null || jti.isBlank() || expiresAt == null) {
            return;
        }
        long remainingSeconds = Duration.between(Instant.now(clock), expiresAt).getSeconds();
        if (remainingSeconds <= 0) {
            return;
        }
        String key = BLACKLIST_PREFIX + jti;
        try {
            stringRedisTemplate.opsForValue().set(key, "1", Duration.ofSeconds(remainingSeconds));
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable while blacklisting access token jti {}", jti, ex);
        }
    }

    @Override
    public boolean isBlacklisted(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        String key = BLACKLIST_PREFIX + jti;
        try {
            return Boolean.TRUE.equals(stringRedisTemplate.hasKey(key));
        } catch (DataAccessException ex) {
            log.warn("Redis unavailable during blacklist check for jti {}. Allowing signature-valid JWT.", jti, ex);
            return false;
        }
    }
}
