package com.Minh.backend.service.impl;

import com.Minh.backend.config.JwtProperties;
import com.Minh.backend.dto.request.LoginRequest;
import com.Minh.backend.dto.request.LogoutRequest;
import com.Minh.backend.dto.request.RefreshTokenRequest;
import com.Minh.backend.dto.request.RegisterRequest;
import com.Minh.backend.dto.response.LoginResponse;
import com.Minh.backend.dto.response.UserProfileResponse;
import com.Minh.backend.entity.RefreshToken;
import com.Minh.backend.entity.User;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.exception.ResourceNotFoundException;
import com.Minh.backend.repository.RefreshTokenRepository;
import com.Minh.backend.repository.UserRepository;
import com.Minh.backend.service.AuthService;
import com.Minh.backend.service.JwtService;
import com.Minh.backend.service.TokenRevocationService;
import com.Minh.backend.util.TokenHashUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Xử lý Authentication với Short-lived JWT Access Token, Refresh Token Rotation,
 * Reuse Detection (thu hồi cả family nếu phát hiện dùng lại token đã revoke) và Instant Revocation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TokenRevocationService tokenRevocationService;
    private final JwtProperties jwtProperties;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * Bước 1: Xác thực username/password -> cấp cặp Access Token + Refresh Token gắn vào 1 familyId mới.
     */
    @Override
    @Transactional
    public LoginResponse login(LoginRequest request) {
        String normalizedUsername = request.getUsername().trim();
        User user = userRepository.findByUsername(normalizedUsername)
                .orElseThrow(() -> new BusinessException("Invalid username or password", HttpStatus.UNAUTHORIZED));

        if (!user.isEnabled()) {
            throw new BusinessException("User account is disabled", HttpStatus.UNAUTHORIZED);
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new BusinessException("Invalid username or password", HttpStatus.UNAUTHORIZED);
        }

        String familyId = UUID.randomUUID().toString();
        return issueTokenPair(user, familyId, null);
    }

    /**
     * Đăng ký tài khoản khách hàng mới (luôn gán cứng ROLE_USER) và cấp cặp token đăng nhập ngay.
     */
    @Override
    @Transactional
    public LoginResponse register(RegisterRequest request) {
        String normalizedUsername = request.getUsername().trim();
        if (userRepository.existsByUsername(normalizedUsername)) {
            throw new BusinessException(
                    "Username already exists: " + normalizedUsername,
                    HttpStatus.CONFLICT
            );
        }

        User newUser = User.builder()
                .username(normalizedUsername)
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .fullName(request.getFullName().trim())
                .role("ROLE_USER")
                .enabled(true)
                .build();
        User saved = userRepository.save(newUser);

        String familyId = UUID.randomUUID().toString();
        return issueTokenPair(saved, familyId, null);
    }

    /**
     * Bước 2 (Refresh Token Rotation):
     * - Token không tồn tại hoặc hết hạn -> 401.
     * - Token đã revoked mà vẫn gửi lên -> Reuse Detection! Commit thu hồi cả familyId rồi ném 401.
     * - Token hợp lệ -> thu hồi token cũ, cấp cặp Access + Refresh Token mới cùng familyId.
     */
    @Override
    public LoginResponse refresh(RefreshTokenRequest request) {
        String rawToken = request.getRefreshToken().trim();
        String tokenHash = TokenHashUtil.sha256Hex(rawToken);

        RefreshToken existing = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new BusinessException("Invalid refresh token", HttpStatus.UNAUTHORIZED));

        if (existing.isRevoked()) {
            // Reuse Detection: chạy trên transaction độc lập để đảm bảo lệnh thu hồi family luôn được commit
            log.warn("Refresh token reuse detected for familyId={}!", existing.getFamilyId());
            transactionTemplate.executeWithoutResult(status ->
                    refreshTokenRepository.revokeAllByFamilyId(existing.getFamilyId())
            );
            throw new BusinessException(
                    "Refresh token reuse detected. Session family revoked.",
                    HttpStatus.UNAUTHORIZED
            );
        }

        Instant now = Instant.now(clock);
        if (!existing.getExpiresAt().isAfter(now)) {
            transactionTemplate.executeWithoutResult(status -> {
                existing.setRevoked(true);
                refreshTokenRepository.save(existing);
            });
            throw new BusinessException("Refresh token expired", HttpStatus.UNAUTHORIZED);
        }

        return transactionTemplate.execute(status -> {
            RefreshToken lockedOrCurrent = refreshTokenRepository.findById(existing.getId())
                    .orElseThrow(() -> new BusinessException("Invalid refresh token", HttpStatus.UNAUTHORIZED));

            User user = lockedOrCurrent.getUser();
            if (!user.isEnabled()) {
                refreshTokenRepository.revokeAllByUserId(user.getId());
                throw new BusinessException("User account is disabled", HttpStatus.UNAUTHORIZED);
            }

            return issueTokenPair(user, lockedOrCurrent.getFamilyId(), lockedOrCurrent);
        });
    }

    /**
     * Bước 3 (Logout): Thu hồi refreshToken (cả family) trong MySQL và blacklist jti của Access Token vào Redis.
     */
    @Override
    @Transactional
    public void logout(String authorizationHeader, LogoutRequest request) {
        blacklistCurrentAccessToken(authorizationHeader);

        if (request != null && request.getRefreshToken() != null && !request.getRefreshToken().isBlank()) {
            String tokenHash = TokenHashUtil.sha256Hex(request.getRefreshToken());
            refreshTokenRepository.findByTokenHash(tokenHash)
                    .ifPresent(token -> refreshTokenRepository.revokeAllByFamilyId(token.getFamilyId()));
        }
    }

    /**
     * Bước 4 (Revoke All): Thu hồi toàn bộ phiên đăng nhập của user và blacklist Access Token hiện tại.
     */
    @Override
    @Transactional
    public void revokeAllSessions(String username, String authorizationHeader) {
        blacklistCurrentAccessToken(authorizationHeader);

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User", "username", username));
        refreshTokenRepository.revokeAllByUserId(user.getId());
    }

    @Override
    @Transactional(readOnly = true)
    public UserProfileResponse getCurrentUser(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User", "username", username));

        return UserProfileResponse.builder()
                .username(user.getUsername())
                .fullName(user.getFullName())
                .role(user.getRole())
                .build();
    }

    private LoginResponse issueTokenPair(User user, String familyId, RefreshToken rotatedFrom) {
        String accessToken = jwtService.generateAccessToken(user.getUsername(), user.getRole());
        String rawRefreshToken = TokenHashUtil.generateOpaqueRefreshToken();
        String tokenHash = TokenHashUtil.sha256Hex(rawRefreshToken);

        RefreshToken newTokenEntity = RefreshToken.builder()
                .user(user)
                .tokenHash(tokenHash)
                .familyId(familyId)
                .expiresAt(Instant.now(clock).plusSeconds(jwtProperties.getRefreshExpirationSeconds()))
                .revoked(false)
                .build();
        RefreshToken savedRefreshToken = refreshTokenRepository.save(newTokenEntity);

        if (rotatedFrom != null) {
            rotatedFrom.setRevoked(true);
            rotatedFrom.setReplacedByTokenId(savedRefreshToken.getId());
            refreshTokenRepository.save(rotatedFrom);
        }

        return LoginResponse.builder()
                .accessToken(accessToken)
                .refreshToken(rawRefreshToken)
                .tokenType("Bearer")
                .expiresIn(jwtProperties.getAccessExpirationSeconds())
                .refreshExpiresIn(jwtProperties.getRefreshExpirationSeconds())
                .username(user.getUsername())
                .fullName(user.getFullName())
                .role(user.getRole())
                .build();
    }

    private void blacklistCurrentAccessToken(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ")) {
            return;
        }
        String rawAccessToken = authorizationHeader.substring(7).trim();
        jwtService.parseAndValidate(rawAccessToken)
                .ifPresent(claims -> tokenRevocationService.blacklistAccessToken(claims.jti(), claims.expiresAt()));
    }
}
