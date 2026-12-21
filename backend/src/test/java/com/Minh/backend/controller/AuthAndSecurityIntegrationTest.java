package com.Minh.backend.controller;

import com.Minh.backend.config.WebhookProperties;
import com.Minh.backend.dto.request.LoginRequest;
import com.Minh.backend.dto.request.LogoutRequest;
import com.Minh.backend.dto.request.RefreshTokenRequest;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.repository.RefreshTokenRepository;
import com.Minh.backend.service.WebhookIdempotencyService;
import com.Minh.backend.util.HmacSignatureUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthAndSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private com.Minh.backend.repository.WebhookEventRepository webhookEventRepository;

    @Autowired
    private WebhookProperties webhookProperties;

    @MockitoBean
    private WebhookIdempotencyService webhookIdempotencyService;

    private final Set<String> blacklistedJtis = ConcurrentHashMap.newKeySet();

    @MockitoBean
    private com.Minh.backend.service.TokenRevocationService tokenRevocationService;

    @BeforeEach
    void setUp() {
        blacklistedJtis.clear();
        refreshTokenRepository.deleteAll();
        webhookEventRepository.deleteAll();

        when(webhookIdempotencyService.acquireLock(any(PaymentProvider.class), anyString())).thenReturn(true);

        org.mockito.Mockito.doAnswer(invocation -> {
            String jti = invocation.getArgument(0);
            blacklistedJtis.add(jti);
            return null;
        }).when(tokenRevocationService).blacklistAccessToken(anyString(), any(Instant.class));

        when(tokenRevocationService.isBlacklisted(anyString()))
                .thenAnswer(invocation -> blacklistedJtis.contains(invocation.<String>getArgument(0)));
    }

    @Test
    void protectedEndpoints_withoutJwt_return401ApiResponse() throws Exception {
        mockMvc.perform(get("/api/v1/admin/summary"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status", is(401)))
                .andExpect(jsonPath("$.message", is("Unauthorized: missing or invalid access token")));

        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status", is(401)));
    }

    @Test
    void webhookIngestion_withoutJwt_remainsPublicAndChecksHmac() throws Exception {
        String payload = "{\"invoiceCode\":\"INV-NON-EXISTENT\",\"amount\":100000,\"transactionRef\":\"TXN-PUB-01\"}";
        String secret = webhookProperties.getSecretKeyForProvider("SEPAY");
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String signature = HmacSignatureUtil.computeSignatureHex(ts, payload, secret);

        mockMvc.perform(post("/api/v1/webhooks/sepay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Event-Id", "evt-public-sec-01")
                        .header("X-Timestamp", ts)
                        .header("X-Signature", signature)
                        .content(payload))
                .andExpect(status().isAccepted());
    }

    @Test
    void login_refreshRotation_reuseDetection_and_logoutBlacklist_flowWorksEndToEnd() throws Exception {
        // 1. Login với tài khoản seed admin/Admin@123
        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setUsername("admin");
        loginRequest.setPassword("Admin@123");

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken", notNullValue()))
                .andExpect(jsonPath("$.data.refreshToken", notNullValue()))
                .andExpect(jsonPath("$.data.username", is("admin")))
                .andReturn();

        JsonNode loginData = objectMapper.readTree(loginResult.getResponse().getContentAsString()).path("data");
        String accessToken1 = loginData.path("accessToken").asText();
        String refreshToken1 = loginData.path("refreshToken").asText();

        // 2. Gọi API protected thành công bằng accessToken1
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username", is("admin")))
                .andExpect(jsonPath("$.data.role", is("ROLE_ADMIN")));

        // 3. Refresh Token Rotation -> nhận accessToken2 + refreshToken2
        RefreshTokenRequest refreshReq1 = new RefreshTokenRequest();
        refreshReq1.setRefreshToken(refreshToken1);

        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(refreshReq1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken", notNullValue()))
                .andExpect(jsonPath("$.data.refreshToken", notNullValue()))
                .andReturn();

        JsonNode refreshData = objectMapper.readTree(refreshResult.getResponse().getContentAsString()).path("data");
        String accessToken2 = refreshData.path("accessToken").asText();
        String refreshToken2 = refreshData.path("refreshToken").asText();

        // 4. Logout bằng accessToken2 + refreshToken2 -> accessToken2 bị blacklist tức thì
        LogoutRequest logoutReq = new LogoutRequest();
        logoutReq.setRefreshToken(refreshToken2);

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken2)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(logoutReq)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken2))
                .andExpect(status().isUnauthorized());

        // 5. Reuse Detection: dùng lại refreshToken1 sau khi rotation -> 401
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(refreshReq1)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshTokenReuseDetection_revokesActiveFamilyToken() throws Exception {
        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setUsername("admin");
        loginRequest.setPassword("Admin@123");

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andReturn();
        String refreshToken1 = objectMapper.readTree(loginResult.getResponse().getContentAsString())
                .path("data").path("refreshToken").asText();

        // Xoay vòng lần 1 -> cấp refreshToken2
        RefreshTokenRequest req1 = new RefreshTokenRequest();
        req1.setRefreshToken(refreshToken1);

        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req1)))
                .andExpect(status().isOk())
                .andReturn();
        String refreshToken2 = objectMapper.readTree(refreshResult.getResponse().getContentAsString())
                .path("data").path("refreshToken").asText();

        // Kẻ tấn công dùng lại refreshToken1 đã bị thu hồi -> 401 & thu hồi luôn refreshToken2 cùng family
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req1)))
                .andExpect(status().isUnauthorized());

        RefreshTokenRequest req2 = new RefreshTokenRequest();
        req2.setRefreshToken(refreshToken2);
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req2)))
                .andExpect(status().isUnauthorized());
    }
}
