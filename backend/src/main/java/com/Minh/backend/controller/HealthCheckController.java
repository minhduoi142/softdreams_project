package com.Minh.backend.controller;

import com.Minh.backend.dto.response.ApiResponse;
import com.Minh.backend.dto.response.HealthCheckResponse;
import com.Minh.backend.service.HealthCheckService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint kiểm tra tình trạng sống của Backend (/api/v1/health) để xác minh kết nối BE-FE.
 */
@RestController
@RequestMapping("/api/v1/health")
@RequiredArgsConstructor
@Tag(name = "Health Check", description = "Service availability check")
public class HealthCheckController {

    private final HealthCheckService healthCheckService;

    @GetMapping
    @Operation(summary = "Check backend health status")
    public ResponseEntity<ApiResponse<HealthCheckResponse>> getHealth() {
        HealthCheckResponse response = healthCheckService.checkHealth();
        return ResponseEntity.ok(ApiResponse.ok(response, "Service is healthy"));
    }
}
