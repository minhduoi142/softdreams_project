package com.Minh.backend.dto.request;

import com.Minh.backend.entity.enums.PaymentProvider;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimulatorSendRequest {

    @Schema(description = "Payment provider", example = "SEPAY")
    @NotNull(message = "Provider is required")
    private PaymentProvider provider;

    @Schema(description = "Event ID (reuse same ID to test idempotency)", example = "evt_sim_001")
    @NotBlank(message = "Event ID is required")
    @Size(max = 128, message = "Event ID must not exceed 128 characters")
    private String eventId;

    @Schema(description = "Target invoice code", example = "INV-2026-001")
    @NotBlank(message = "Invoice code is required")
    @Size(max = 64, message = "Invoice code must not exceed 64 characters")
    private String invoiceCode;

    @Schema(description = "Payment amount", example = "500000.00")
    @NotNull(message = "Amount is required")
    private BigDecimal amount;

    @Schema(description = "External bank transaction reference", example = "FT-SIM-001")
    @Size(max = 128, message = "Transaction reference must not exceed 128 characters")
    private String transactionRef;

    @Schema(description = "Send intentionally invalid HMAC signature (expects 401)", example = "false")
    private boolean invalidSignature;

    @Schema(description = "Send intentionally expired timestamp > 300s (expects 401)", example = "false")
    private boolean expiredTimestamp;

    @Schema(description = "Number of deliveries to simulate (1-5)", example = "1")
    @Builder.Default
    @Min(value = 1, message = "Send count must be at least 1")
    @Max(value = 5, message = "Send count must not exceed 5")
    private int sendCount = 1;
}
