package com.Minh.backend.controller;

import com.Minh.backend.dto.response.ApiResponse;
import com.Minh.backend.dto.response.WebhookAckResponse;
import com.Minh.backend.service.WebhookIngestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cổng tiếp nhận Webhook callback từ đối tác thanh toán (SEPAY, PAYOS).
 * Luồng: Controller -> WebhookIngestionService (Xác thực chữ ký -> Idempotency 2 lớp -> Lưu PENDING -> Đẩy JobRunr).
 * Mọi request hợp lệ (kể cả gửi trùng) đều trả 202 Accepted để đối tác ngừng retry.
 */
@RestController
@RequestMapping("/api/v1/webhooks")
@RequiredArgsConstructor
@Tag(name = "Webhook Ingestion", description = "Receive HMAC-SHA256 signed payment webhooks")
public class WebhookController {

    private final WebhookIngestionService webhookIngestionService;

    @PostMapping("/{provider}")
    @Operation(
            summary = "Ingest payment webhook",
            description = "Verifies X-Timestamp (+/- 300s) and HMAC-SHA256 X-Signature, enforces 2-layer idempotency (Redis + MySQL), and enqueues JobRunr processing."
    )
    public ResponseEntity<ApiResponse<WebhookAckResponse>> receiveWebhook(
            @Parameter(description = "Payment provider (sepay | payos)", example = "sepay")
            @PathVariable("provider") String provider,
            @Parameter(description = "Unique event ID from payment provider", example = "evt_20261216_001")
            @RequestHeader(value = "X-Event-Id", required = false) String eventId,
            @Parameter(description = "Unix epoch seconds when webhook was signed", example = "1797404270")
            @RequestHeader(value = "X-Timestamp", required = false) String timestampHeader,
            @Parameter(description = "Lowercase hex HMAC-SHA256 of '{timestamp}.{rawBody}'")
            @RequestHeader(value = "X-Signature", required = false) String signatureHeader,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Raw JSON payload signed by the payment provider"
            )
            @RequestBody(required = false) String rawBody
    ) {
        WebhookAckResponse ack = webhookIngestionService.ingest(
                provider,
                eventId,
                timestampHeader,
                signatureHeader,
                rawBody
        );
        String message = ack.isDuplicate()
                ? "Duplicate webhook ignored"
                : "Webhook accepted for asynchronous processing";
        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(ApiResponse.<WebhookAckResponse>builder()
                        .status(HttpStatus.ACCEPTED.value())
                        .message(message)
                        .data(ack)
                        .errors(null)
                        .build());
    }
}
