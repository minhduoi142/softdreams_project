package com.Minh.backend.service;

import com.Minh.backend.entity.enums.PaymentProvider;

public interface WebhookIdempotencyService {

    boolean acquireLock(PaymentProvider provider, String eventId);

    void releaseLock(PaymentProvider provider, String eventId);
}
