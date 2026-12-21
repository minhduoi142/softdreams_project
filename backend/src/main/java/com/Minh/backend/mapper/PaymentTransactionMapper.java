package com.Minh.backend.mapper;

import com.Minh.backend.dto.response.PaymentTransactionResponse;
import com.Minh.backend.entity.PaymentTransaction;
import org.springframework.stereotype.Component;

@Component
public class PaymentTransactionMapper {

    public PaymentTransactionResponse toResponse(PaymentTransaction transaction) {
        if (transaction == null) {
            return null;
        }
        return PaymentTransactionResponse.builder()
                .id(transaction.getId())
                .invoiceId(transaction.getInvoice().getId())
                .webhookEventId(transaction.getWebhookEvent().getId())
                .provider(transaction.getProvider())
                .externalTxRef(transaction.getExternalTxRef())
                .amount(transaction.getAmount())
                .balanceAfter(transaction.getBalanceAfter())
                .createdAt(transaction.getCreatedAt())
                .build();
    }
}
