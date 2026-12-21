package com.Minh.backend.dto.response;

import com.Minh.backend.entity.enums.InvoiceStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InvoiceResponse {

    private Long id;
    private String invoiceCode;
    private String customerName;
    private String servicePackageCode;
    private String servicePackageName;
    private String ownerUsername;
    private BigDecimal totalAmount;
    private BigDecimal paidAmount;
    private BigDecimal overpaidAmount;
    private InvoiceStatus status;
    private Long version;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant createdAt;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant updatedAt;
}
