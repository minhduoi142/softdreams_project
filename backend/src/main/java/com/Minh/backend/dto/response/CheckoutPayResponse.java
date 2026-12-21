package com.Minh.backend.dto.response;

import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookAckStatus;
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
public class CheckoutPayResponse {

    private String invoiceCode;
    private PaymentProvider provider;
    private String eventId;
    private BigDecimal amount;
    private String transactionRef;
    private WebhookAckStatus ackStatus;
    private String message;
}
