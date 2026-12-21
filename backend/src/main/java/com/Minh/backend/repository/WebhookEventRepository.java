package com.Minh.backend.repository;

import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface WebhookEventRepository
        extends JpaRepository<WebhookEvent, Long>, WebhookEventRepositoryCustom {

    // Giữ lại cho Idempotency Lớp 2 tại WebhookIngestionServiceImpl
    Optional<WebhookEvent> findByProviderAndEventId(PaymentProvider provider, String eventId);

    long countByStatus(WebhookEventStatus status);
}
