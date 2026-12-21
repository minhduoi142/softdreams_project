package com.Minh.backend.dto.request;

import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.Instant;

/**
 * Bộ lọc động cho API tra cứu Audit Log Webhook (GET /api/v1/admin/webhooks).
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WebhookFilterRequest {

    @Schema(description = "Filter by webhook processing status", example = "DEAD_LETTER")
    private WebhookEventStatus status;

    @Schema(description = "Filter by payment provider", example = "SEPAY")
    private PaymentProvider provider;

    @Schema(description = "Exact match by provider event ID", example = "evt_20261216_001")
    private String eventId;

    @Schema(description = "Filter events created at or after this UTC ISO-8601 timestamp", example = "2026-12-16T00:00:00Z")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private Instant fromDate;

    @Schema(description = "Filter events created at or before this UTC ISO-8601 timestamp", example = "2026-12-17T23:59:59Z")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private Instant toDate;
}
