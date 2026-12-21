package com.Minh.backend.controller;

import com.Minh.backend.dto.response.ApiResponse;
import com.Minh.backend.dto.response.DashboardSummaryResponse;
import com.Minh.backend.service.WebhookAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API thống kê KPI tổng hợp cho Dashboard vận hành.
 */
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Webhook Admin", description = "Dashboard summary KPIs and webhook audit operations")
public class AdminDashboardController {

    private final WebhookAdminService webhookAdminService;

    @GetMapping("/summary")
    @Operation(summary = "Get aggregated invoice and webhook KPIs for Dashboard")
    public ResponseEntity<ApiResponse<DashboardSummaryResponse>> getDashboardSummary() {
        DashboardSummaryResponse summary = webhookAdminService.getDashboardSummary();
        return ResponseEntity.ok(ApiResponse.ok(summary, "Dashboard summary retrieved successfully"));
    }
}
