package com.Minh.backend.dto.response;

import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WebhookEventResponse {

    private Long id;
    private PaymentProvider provider;
    private String eventId;
    private String rawPayload;
    private WebhookEventStatus status;
    private int retryCount;
    private String errorMessage;
    private String jobId;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant processedAt;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant createdAt;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant updatedAt;
}
