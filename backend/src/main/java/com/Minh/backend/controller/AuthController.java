package com.Minh.backend.controller;

import com.Minh.backend.dto.request.LoginRequest;
import com.Minh.backend.dto.request.LogoutRequest;
import com.Minh.backend.dto.request.RefreshTokenRequest;
import com.Minh.backend.dto.request.RegisterRequest;
import com.Minh.backend.dto.response.ApiResponse;
import com.Minh.backend.dto.response.LoginResponse;
import com.Minh.backend.dto.response.UserProfileResponse;
import com.Minh.backend.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller xử lý xác thực JWT Dashboard, Refresh Token Rotation và thu hồi phiên đăng nhập.
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "JWT Login, Refresh Token Rotation, Logout & Session Revocation")
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    @SecurityRequirements
    @Operation(summary = "Đăng nhập Dashboard / Cổng khách hàng nhận Access Token và Refresh Token")
    public ResponseEntity<ApiResponse<LoginResponse>> login(@Valid @RequestBody LoginRequest request) {
        LoginResponse response = authService.login(request);
        return ResponseEntity.ok(ApiResponse.ok(response, "Login successful"));
    }

    @PostMapping("/register")
    @SecurityRequirements
    @Operation(summary = "Đăng ký tài khoản khách hàng EasyBooks mới (ROLE_USER)")
    public ResponseEntity<ApiResponse<LoginResponse>> register(@Valid @RequestBody RegisterRequest request) {
        LoginResponse response = authService.register(request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.created(response, "Registration successful"));
    }

    @PostMapping("/refresh")
    @SecurityRequirements
    @Operation(summary = "Xoay vòng Refresh Token để cấp cặp token mới (có phát hiện reuse)")
    public ResponseEntity<ApiResponse<LoginResponse>> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        LoginResponse response = authService.refresh(request);
        return ResponseEntity.ok(ApiResponse.ok(response, "Token refreshed"));
    }

    @PostMapping("/logout")
    @Operation(summary = "Đăng xuất phiên hiện tại: blacklist Access Token trên Redis và thu hồi Refresh Token")
    public ResponseEntity<ApiResponse<Void>> logout(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader,
            @RequestBody(required = false) LogoutRequest request
    ) {
        authService.logout(authorizationHeader, request);
        return ResponseEntity.ok(ApiResponse.ok(null, "Logged out successfully"));
    }

    @PostMapping("/revoke-all")
    @Operation(summary = "Thu hồi toàn bộ phiên đăng nhập của người dùng hiện tại")
    public ResponseEntity<ApiResponse<Void>> revokeAll(
            Authentication authentication,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader
    ) {
        authService.revokeAllSessions(authentication.getName(), authorizationHeader);
        return ResponseEntity.ok(ApiResponse.ok(null, "All sessions revoked"));
    }

    @GetMapping("/me")
    @Operation(summary = "Lấy thông tin tài khoản đang đăng nhập")
    public ResponseEntity<ApiResponse<UserProfileResponse>> me(Authentication authentication) {
        UserProfileResponse profile = authService.getCurrentUser(authentication.getName());
        return ResponseEntity.ok(ApiResponse.ok(profile));
    }
}
