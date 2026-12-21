package com.Minh.backend.controller;

import com.Minh.backend.dto.request.SimulatorSendRequest;
import com.Minh.backend.dto.response.ApiResponse;
import com.Minh.backend.dto.response.SimulatorSendResponse;
import com.Minh.backend.service.SimulatorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API tiện ích giả lập đối tác thanh toán (dùng cho Dashboard/Swagger ở môi trường dev):
 * Backend giữ secretKey, ký HMAC-SHA256 hộ và gọi vào đúng luồng ingestion để test các kịch bản lỗi/trùng lặp.
 */
@RestController
@RequestMapping("/api/v1/simulator")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Webhook Simulator", description = "Sign HMAC-SHA256 payloads and simulate webhook deliveries")
public class SimulatorController {

    private final SimulatorService simulatorService;

    @PostMapping("/sign-and-send")
    @Operation(
            summary = "Sign and send simulated webhook",
            description = "Helper endpoint to sign a webhook payload with provider secret and simulate valid, duplicate, expired-timestamp, or invalid-signature deliveries."
    )
    public ResponseEntity<ApiResponse<SimulatorSendResponse>> signAndSend(
            @Valid @RequestBody SimulatorSendRequest request
    ) {
        SimulatorSendResponse result = simulatorService.signAndSend(request);
        return ResponseEntity.ok(ApiResponse.ok(result, "Simulation executed"));
    }
}
