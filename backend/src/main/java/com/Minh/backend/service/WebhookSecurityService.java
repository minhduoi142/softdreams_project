package com.Minh.backend.service;

import com.Minh.backend.entity.enums.PaymentProvider;

public interface WebhookSecurityService {

    PaymentProvider validateAndAuthenticate(
            String providerParam,
            String eventId,
            String timestampHeader,
            String signatureHeader,
            String rawBody
    );

    long parseTimestampOrThrow(String timestampHeader);
}
