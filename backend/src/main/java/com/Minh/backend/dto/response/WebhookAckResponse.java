package com.Minh.backend.dto.response;

import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookAckStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WebhookAckResponse {

    private Long webhookEventId;
    private PaymentProvider provider;
    private String eventId;
    private WebhookAckStatus ackStatus;
    private boolean duplicate;
}
