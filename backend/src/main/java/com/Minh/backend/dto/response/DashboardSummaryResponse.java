package com.Minh.backend.dto.response;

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
public class DashboardSummaryResponse {

    private long totalInvoices;
    private long unpaidInvoices;
    private long partialInvoices;
    private long paidInvoices;
    private long cancelledInvoices;
    private BigDecimal totalCollectedAmount;
    private BigDecimal totalOverpaidAmount;
    private long totalWebhookEvents;
    private long processedWebhooks;
    private long deadLetterWebhooks;
    private long pendingWebhooks;
}
