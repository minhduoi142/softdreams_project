package com.Minh.backend.service;

import java.time.Instant;
import java.util.Optional;

public interface JwtService {

    String generateAccessToken(String username, String role);

    Optional<JwtClaims> parseAndValidate(String token);

    record JwtClaims(String jti, String username, String role, Instant expiresAt) {
    }
}
