package com.Minh.backend.dto.response;

import com.Minh.backend.entity.enums.PaymentProvider;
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
public class PaymentTransactionResponse {

    private Long id;
    private Long invoiceId;
    private Long webhookEventId;
    private PaymentProvider provider;
    private String externalTxRef;
    private BigDecimal amount;
    private BigDecimal balanceAfter;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant createdAt;
}
