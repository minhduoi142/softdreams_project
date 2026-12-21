package com.Minh.backend.service.impl;

import com.Minh.backend.config.JwtProperties;
import com.Minh.backend.dto.request.LoginRequest;
import com.Minh.backend.dto.request.LogoutRequest;
import com.Minh.backend.dto.request.RefreshTokenRequest;
import com.Minh.backend.dto.request.RegisterRequest;
import com.Minh.backend.dto.response.LoginResponse;
import com.Minh.backend.entity.RefreshToken;
import com.Minh.backend.entity.User;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.repository.RefreshTokenRepository;
import com.Minh.backend.repository.UserRepository;
import com.Minh.backend.service.JwtService;
import com.Minh.backend.service.TokenRevocationService;
import com.Minh.backend.util.TokenHashUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtService jwtService;
    @Mock
    private TokenRevocationService tokenRevocationService;
    @Mock
    private TransactionTemplate transactionTemplate;

    private JwtProperties jwtProperties;
    private Clock fixedClock;
    private AuthServiceImpl authService;
    private User adminUser;

    @BeforeEach
    void setUp() {
        jwtProperties = new JwtProperties();
        jwtProperties.setAccessExpirationSeconds(900);
        jwtProperties.setRefreshExpirationSeconds(604800);
        fixedClock = Clock.fixed(Instant.parse("2026-12-18T10:00:00Z"), ZoneOffset.UTC);

        authService = new AuthServiceImpl(
                userRepository,
                refreshTokenRepository,
                passwordEncoder,
                jwtService,
                tokenRevocationService,
                jwtProperties,
                transactionTemplate,
                fixedClock
        );

        adminUser = new User();
        adminUser.setId(1L);
        adminUser.setUsername("admin");
        adminUser.setPasswordHash("hashed");
        adminUser.setFullName("System Administrator");
        adminUser.setRole("ROLE_ADMIN");
        adminUser.setEnabled(true);
    }

    @Test
    void login_validCredentials_returnsJwtAndSavesRefreshToken() {
        LoginRequest req = new LoginRequest();
        req.setUsername("admin");
        req.setPassword("Admin@123");

        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(adminUser));
        when(passwordEncoder.matches("Admin@123", "hashed")).thenReturn(true);
        when(jwtService.generateAccessToken("admin", "ROLE_ADMIN")).thenReturn("jwt-access-1");
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> {
            RefreshToken rt = inv.getArgument(0);
            rt.setId(10L);
            return rt;
        });

        LoginResponse res = authService.login(req);

        assertThat(res.getAccessToken()).isEqualTo("jwt-access-1");
        assertThat(res.getRefreshToken()).isNotBlank();
        assertThat(res.getUsername()).isEqualTo("admin");
        verify(refreshTokenRepository).save(any(RefreshToken.class));
    }

    @Test
    void login_wrongPassword_throwsUnauthorizedBusinessException() {
        LoginRequest req = new LoginRequest();
        req.setUsername("admin");
        req.setPassword("wrong");

        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(adminUser));
        when(passwordEncoder.matches("wrong", "hashed")).thenReturn(false);

        assertThatThrownBy(() -> authService.login(req))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void refresh_revokedToken_triggersReuseDetectionAndRevokesFamily() {
        String raw = "reused-token-value";
        String hash = TokenHashUtil.sha256Hex(raw);
        RefreshToken revokedToken = RefreshToken.builder()
                .user(adminUser)
                .tokenHash(hash)
                .familyId("fam-99")
                .expiresAt(Instant.parse("2026-12-25T10:00:00Z"))
                .revoked(true)
                .build();
        revokedToken.setId(5L);

        when(refreshTokenRepository.findByTokenHash(hash)).thenReturn(Optional.of(revokedToken));
        doAnswer(inv -> {
            Consumer<TransactionStatus> callback = inv.getArgument(0);
            callback.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());

        RefreshTokenRequest req = new RefreshTokenRequest();
        req.setRefreshToken(raw);

        assertThatThrownBy(() -> authService.refresh(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("reuse detected");

        verify(refreshTokenRepository).revokeAllByFamilyId("fam-99");
    }

    @Test
    void refresh_validToken_rotatesAndRevokesPreviousToken() {
        String raw = "valid-refresh-token";
        String hash = TokenHashUtil.sha256Hex(raw);
        RefreshToken activeToken = RefreshToken.builder()
                .user(adminUser)
                .tokenHash(hash)
                .familyId("fam-12")
                .expiresAt(Instant.parse("2026-12-25T10:00:00Z"))
                .revoked(false)
                .build();
        activeToken.setId(12L);

        when(refreshTokenRepository.findByTokenHash(hash)).thenReturn(Optional.of(activeToken));
        when(refreshTokenRepository.findById(12L)).thenReturn(Optional.of(activeToken));
        when(jwtService.generateAccessToken("admin", "ROLE_ADMIN")).thenReturn("jwt-access-2");
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> {
            RefreshToken rt = inv.getArgument(0);
            if (rt.getId() == null) {
                rt.setId(13L);
            }
            return rt;
        });
        when(transactionTemplate.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(mock(TransactionStatus.class));
        });

        RefreshTokenRequest req = new RefreshTokenRequest();
        req.setRefreshToken(raw);

        LoginResponse res = authService.refresh(req);

        assertThat(res.getAccessToken()).isEqualTo("jwt-access-2");
        assertThat(res.getRefreshToken()).isNotBlank().isNotEqualTo(raw);
        assertThat(activeToken.isRevoked()).isTrue();
        assertThat(activeToken.getReplacedByTokenId()).isEqualTo(13L);
    }

    @Test
    void logout_blacklistsAccessTokenAndRevokesRefreshFamily() {
        Instant exp = Instant.parse("2026-12-18T10:15:00Z");
        when(jwtService.parseAndValidate("jwt-abc"))
                .thenReturn(Optional.of(new JwtService.JwtClaims("jti-123", "admin", "ROLE_ADMIN", exp)));

        String rawRefresh = "refresh-xyz";
        String hash = TokenHashUtil.sha256Hex(rawRefresh);
        RefreshToken rt = RefreshToken.builder()
                .familyId("fam-20")
                .build();
        rt.setId(20L);
        when(refreshTokenRepository.findByTokenHash(hash)).thenReturn(Optional.of(rt));

        LogoutRequest logoutReq = new LogoutRequest();
        logoutReq.setRefreshToken(rawRefresh);

        authService.logout("Bearer jwt-abc", logoutReq);

        verify(tokenRevocationService).blacklistAccessToken("jti-123", exp);
        verify(refreshTokenRepository).revokeAllByFamilyId("fam-20");
    }

    @Test
    void revokeAllSessions_blacklistsAccessTokenAndRevokesAllUserTokens() {
        Instant exp = Instant.parse("2026-12-18T10:15:00Z");
        when(jwtService.parseAndValidate("jwt-abc"))
                .thenReturn(Optional.of(new JwtService.JwtClaims("jti-999", "admin", "ROLE_ADMIN", exp)));
        when(userRepository.findByUsername("admin")).thenReturn(Optional.of(adminUser));

        authService.revokeAllSessions("admin", "Bearer jwt-abc");

        verify(tokenRevocationService).blacklistAccessToken(eq("jti-999"), eq(exp));
        verify(refreshTokenRepository).revokeAllByUserId(1L);
        verify(refreshTokenRepository, never()).revokeAllByFamilyId(any());
    }

    @Test
    void register_newUsername_createsRoleUserAndIssuesTokens() {
        RegisterRequest req = new RegisterRequest();
        req.setUsername("khachhang01");
        req.setPassword("Pass@123");
        req.setFullName("Cong ty ABC");

        when(userRepository.existsByUsername("khachhang01")).thenReturn(false);
        when(passwordEncoder.encode("Pass@123")).thenReturn("encoded-pass");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(50L);
            return u;
        });
        when(jwtService.generateAccessToken("khachhang01", "ROLE_USER")).thenReturn("jwt-user-1");
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> {
            RefreshToken rt = inv.getArgument(0);
            rt.setId(100L);
            return rt;
        });

        LoginResponse res = authService.register(req);

        assertThat(res.getAccessToken()).isEqualTo("jwt-user-1");
        assertThat(res.getUsername()).isEqualTo("khachhang01");
        assertThat(res.getRole()).isEqualTo("ROLE_USER");
        assertThat(res.getFullName()).isEqualTo("Cong ty ABC");
    }

    @Test
    void register_duplicateUsername_throwsConflictBusinessException() {
        RegisterRequest req = new RegisterRequest();
        req.setUsername("admin");
        req.setPassword("Pass@123");
        req.setFullName("Duplicate");

        when(userRepository.existsByUsername("admin")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(req))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }
}
