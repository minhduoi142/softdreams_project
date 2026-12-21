package com.Minh.backend.service.impl;

import com.Minh.backend.config.WebhookProperties;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.exception.WebhookAuthenticationException;
import com.Minh.backend.util.HmacSignatureUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookSecurityServiceImplTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-16T07:00:00Z");
    private static final String SECRET = "sepay-test-secret";

    private WebhookSecurityServiceImpl securityService;

    @BeforeEach
    void setUp() {
        WebhookProperties props = new WebhookProperties();
        props.setTimestampToleranceSeconds(300L);
        WebhookProperties.ProviderProperties sepayProps = new WebhookProperties.ProviderProperties();
        sepayProps.setSecretKey(SECRET);
        props.setProviders(Map.of("sepay", sepayProps));

        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        securityService = new WebhookSecurityServiceImpl(props, fixedClock);
    }

    @Test
    void validateAndAuthenticate_succeedsWithinToleranceAndValidSignature() {
        String ts = String.valueOf(FIXED_NOW.minusSeconds(120).getEpochSecond());
        String body = "{\"invoiceCode\":\"INV-1\",\"amount\":50000}";
        String sig = HmacSignatureUtil.computeSignatureHex(ts, body, SECRET);

        PaymentProvider provider = securityService.validateAndAuthenticate("sepay", "evt-1", ts, sig, body);

        assertThat(provider).isEqualTo(PaymentProvider.SEPAY);
    }

    @Test
    void validateAndAuthenticate_throws401WhenTimestampExceeds300Seconds() {
        String expiredTs = String.valueOf(FIXED_NOW.minusSeconds(301).getEpochSecond());
        String body = "{\"invoiceCode\":\"INV-1\",\"amount\":50000}";
        String sig = HmacSignatureUtil.computeSignatureHex(expiredTs, body, SECRET);

        assertThatThrownBy(() -> securityService.validateAndAuthenticate("sepay", "evt-1", expiredTs, sig, body))
                .isInstanceOf(WebhookAuthenticationException.class)
                .hasMessageContaining("tolerance");
    }

    @Test
    void validateAndAuthenticate_throws401WhenSignatureIsInvalid() {
        String ts = String.valueOf(FIXED_NOW.getEpochSecond());
        String body = "{\"invoiceCode\":\"INV-1\",\"amount\":50000}";

        assertThatThrownBy(() -> securityService.validateAndAuthenticate("sepay", "evt-1", ts, "bad-sig", body))
                .isInstanceOf(WebhookAuthenticationException.class)
                .hasMessageContaining("Invalid webhook signature");
    }

    @Test
    void validateAndAuthenticate_throws400WhenProviderUnsupportedOrEventIdBlank() {
        String ts = String.valueOf(FIXED_NOW.getEpochSecond());

        assertThatThrownBy(() -> securityService.validateAndAuthenticate("unknown", "evt-1", ts, "sig", "{}"))
                .isInstanceOf(BusinessException.class);

        assertThatThrownBy(() -> securityService.validateAndAuthenticate("sepay", " ", ts, "sig", "{}"))
                .isInstanceOf(BusinessException.class);
    }
}
