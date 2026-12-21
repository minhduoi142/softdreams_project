package com.Minh.backend.service;

import com.Minh.backend.dto.request.LoginRequest;
import com.Minh.backend.dto.request.LogoutRequest;
import com.Minh.backend.dto.request.RefreshTokenRequest;
import com.Minh.backend.dto.request.RegisterRequest;
import com.Minh.backend.dto.response.LoginResponse;
import com.Minh.backend.dto.response.UserProfileResponse;

public interface AuthService {

    LoginResponse login(LoginRequest request);

    LoginResponse register(RegisterRequest request);

    LoginResponse refresh(RefreshTokenRequest request);

    void logout(String authorizationHeader, LogoutRequest request);

    void revokeAllSessions(String username, String authorizationHeader);

    UserProfileResponse getCurrentUser(String username);
}
