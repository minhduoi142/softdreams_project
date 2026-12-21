package com.Minh.backend.service.impl;

import com.Minh.backend.config.WebhookProperties;
import com.Minh.backend.entity.enums.PaymentProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebhookIdempotencyServiceImplTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private WebhookProperties webhookProperties;
    private WebhookIdempotencyServiceImpl service;

    @BeforeEach
    void setUp() {
        webhookProperties = new WebhookProperties();
        webhookProperties.setIdempotencyTtlHours(24L);
        webhookProperties.setIdempotencyJitterSeconds(3600L);
        service = new WebhookIdempotencyServiceImpl(stringRedisTemplate, webhookProperties);
    }

    @Test
    void acquireLock_usesBaseTtlPlusNonNegativeJitterWithinBounds() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq("webhook:idemp:SEPAY:evt-jitter"), eq("1"), any(Duration.class)))
                .thenReturn(Boolean.TRUE);

        int attempts = 20;
        for (int i = 0; i < attempts; i++) {
            assertThat(service.acquireLock(PaymentProvider.SEPAY, "evt-jitter")).isTrue();
        }

        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations, times(attempts))
                .setIfAbsent(eq("webhook:idemp:SEPAY:evt-jitter"), eq("1"), ttlCaptor.capture());

        Set<Long> observedSeconds = new HashSet<>();
        for (Duration ttl : ttlCaptor.getAllValues()) {
            long seconds = ttl.getSeconds();
            assertThat(seconds).isBetween(86_400L, 90_000L);
            observedSeconds.add(seconds);
        }
        assertThat(observedSeconds.size()).isGreaterThan(1);
    }

    @Test
    void acquireLock_whenJitterIsZero_usesExactBaseTtl() {
        webhookProperties.setIdempotencyJitterSeconds(0L);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent("webhook:idemp:PAYOS:evt-fixed", "1", Duration.ofHours(24)))
                .thenReturn(Boolean.TRUE);

        boolean acquired = service.acquireLock(PaymentProvider.PAYOS, "  evt-fixed ");

        assertThat(acquired).isTrue();
        verify(valueOperations).setIfAbsent("webhook:idemp:PAYOS:evt-fixed", "1", Duration.ofHours(24));
    }

    @Test
    void acquireLock_whenRedisReturnsFalse_returnsFalseAsDuplicate() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq("webhook:idemp:SEPAY:evt-dup"), eq("1"), any(Duration.class)))
                .thenReturn(Boolean.FALSE);

        boolean acquired = service.acquireLock(PaymentProvider.SEPAY, "evt-dup");

        assertThat(acquired).isFalse();
    }

    @Test
    void acquireLock_whenRedisThrowsDataAccessException_fallsBackToTrue() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(eq("webhook:idemp:SEPAY:evt-down"), eq("1"), any(Duration.class)))
                .thenThrow(new DataAccessResourceFailureException("Redis down"));

        boolean acquired = service.acquireLock(PaymentProvider.SEPAY, "evt-down");

        assertThat(acquired).isTrue();
    }

    @Test
    void releaseLock_deletesExpectedRedisKey() {
        service.releaseLock(PaymentProvider.SEPAY, " evt-1 ");

        verify(stringRedisTemplate).delete("webhook:idemp:SEPAY:evt-1");
    }
}
