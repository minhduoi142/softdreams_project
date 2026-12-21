package com.Minh.backend.service.impl;

import com.Minh.backend.config.JwtProperties;
import com.Minh.backend.service.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceImplTest {

    private static final String TEST_SECRET =
            "test-secret-key-with-at-least-32-bytes-length-for-hs256-signing";

    private JwtProperties jwtProperties;
    private Clock fixedClock;
    private JwtServiceImpl jwtService;

    @BeforeEach
    void setUp() {
        jwtProperties = new JwtProperties();
        jwtProperties.setSecret(TEST_SECRET);
        jwtProperties.setAccessExpirationSeconds(900);
        jwtProperties.setRefreshExpirationSeconds(604800);

        fixedClock = Clock.fixed(Instant.parse("2026-12-18T10:00:00Z"), ZoneOffset.UTC);
        jwtService = new JwtServiceImpl(jwtProperties, fixedClock);
    }

    @Test
    void generateAndParse_validToken_returnsClaims() {
        String token = jwtService.generateAccessToken("admin", "ROLE_ADMIN");

        Optional<JwtService.JwtClaims> claims = jwtService.parseAndValidate(token);
        assertThat(claims).isPresent();
        assertThat(claims.get().username()).isEqualTo("admin");
        assertThat(claims.get().role()).isEqualTo("ROLE_ADMIN");
        assertThat(claims.get().jti()).isNotBlank();
        assertThat(claims.get().expiresAt()).isEqualTo(Instant.parse("2026-12-18T10:15:00Z"));
    }

    @Test
    void parseAndValidate_expiredToken_returnsEmpty() {
        String token = jwtService.generateAccessToken("admin", "ROLE_ADMIN");

        Clock laterClock = Clock.fixed(Instant.parse("2026-12-18T10:16:00Z"), ZoneOffset.UTC);
        JwtServiceImpl laterJwtService = new JwtServiceImpl(jwtProperties, laterClock);

        assertThat(laterJwtService.parseAndValidate(token)).isEmpty();
    }

    @Test
    void parseAndValidate_tamperedToken_returnsEmpty() {
        String token = jwtService.generateAccessToken("admin", "ROLE_ADMIN");
        String tampered = token.substring(0, token.length() - 2) + "xx";

        assertThat(jwtService.parseAndValidate(tampered)).isEmpty();
        assertThat(jwtService.parseAndValidate("   ")).isEmpty();
        assertThat(jwtService.parseAndValidate(null)).isEmpty();
    }
}
