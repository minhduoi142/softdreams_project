package com.Minh.backend.service;

import java.time.Instant;

public interface TokenRevocationService {

    void blacklistAccessToken(String jti, Instant expiresAt);

    boolean isBlacklisted(String jti);
}
