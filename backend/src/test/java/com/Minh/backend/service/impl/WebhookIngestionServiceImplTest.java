package com.Minh.backend.service.impl;

import com.Minh.backend.dto.response.WebhookAckResponse;
import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookAckStatus;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import com.Minh.backend.repository.WebhookEventRepository;
import com.Minh.backend.service.WebhookIdempotencyService;
import com.Minh.backend.service.WebhookProcessingService;
import com.Minh.backend.service.WebhookSecurityService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jobrunr.jobs.JobId;
import org.jobrunr.jobs.lambdas.JobLambda;
import org.jobrunr.scheduling.JobScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebhookIngestionServiceImplTest {

    @Mock
    private WebhookSecurityService webhookSecurityService;
    @Mock
    private WebhookIdempotencyService webhookIdempotencyService;
    @Mock
    private WebhookProcessingService webhookProcessingService;
    @Mock
    private WebhookEventRepository webhookEventRepository;
    @Mock
    private JobScheduler jobScheduler;
    @Mock
    private TransactionTemplate transactionTemplate;

    private WebhookIngestionServiceImpl ingestionService;

    @BeforeEach
    void setUp() {
        ingestionService = new WebhookIngestionServiceImpl(
                webhookSecurityService,
                webhookIdempotencyService,
                webhookProcessingService,
                webhookEventRepository,
                jobScheduler,
                new ObjectMapper(),
                transactionTemplate
        );
    }

    @Test
    void ingest_ignoresDuplicateWhenRedisLockNotAcquired() {
        String body = "{\"invoiceCode\":\"INV-1\",\"amount\":10000}";
        when(webhookSecurityService.validateAndAuthenticate("sepay", "evt-dup", "1797404270", "sig", body))
                .thenReturn(PaymentProvider.SEPAY);
        when(webhookSecurityService.parseTimestampOrThrow("1797404270")).thenReturn(1797404270L);
        when(webhookIdempotencyService.acquireLock(PaymentProvider.SEPAY, "evt-dup")).thenReturn(false);

        WebhookAckResponse ack = ingestionService.ingest("sepay", "evt-dup", "1797404270", "sig", body);

        assertThat(ack.isDuplicate()).isTrue();
        assertThat(ack.getAckStatus()).isEqualTo(WebhookAckStatus.DUPLICATE_IGNORED);
        verify(webhookEventRepository, never()).saveAndFlush(any());
        verify(jobScheduler, never()).enqueue(any(JobLambda.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void ingest_fallsBackToMySqlUniqueConstraintOnRaceDuplicate() {
        String body = "{\"invoiceCode\":\"INV-1\",\"amount\":10000}";
        when(webhookSecurityService.validateAndAuthenticate("sepay", "evt-race", "1797404270", "sig", body))
                .thenReturn(PaymentProvider.SEPAY);
        when(webhookSecurityService.parseTimestampOrThrow("1797404270")).thenReturn(1797404270L);
        when(webhookIdempotencyService.acquireLock(PaymentProvider.SEPAY, "evt-race")).thenReturn(true);
        when(transactionTemplate.execute(any(TransactionCallback.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry"));

        WebhookEvent existing = WebhookEvent.builder()
                .provider(PaymentProvider.SEPAY)
                .eventId("evt-race")
                .status(WebhookEventStatus.PROCESSED)
                .build();
        existing.setId(55L);
        when(webhookEventRepository.findByProviderAndEventId(PaymentProvider.SEPAY, "evt-race"))
                .thenReturn(Optional.of(existing));

        WebhookAckResponse ack = ingestionService.ingest("sepay", "evt-race", "1797404270", "sig", body);

        assertThat(ack.isDuplicate()).isTrue();
        assertThat(ack.getAckStatus()).isEqualTo(WebhookAckStatus.DUPLICATE_IGNORED);
        assertThat(ack.getWebhookEventId()).isEqualTo(55L);
        verify(jobScheduler, never()).enqueue(any(JobLambda.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void ingest_persistsPendingEventAndEnqueuesJobRunrForNewEvent() {
        String body = "{\"invoiceCode\":\"INV-1\",\"amount\":10000}";
        when(webhookSecurityService.validateAndAuthenticate("sepay", "evt-new", "1797404270", "sig", body))
                .thenReturn(PaymentProvider.SEPAY);
        when(webhookSecurityService.parseTimestampOrThrow("1797404270")).thenReturn(1797404270L);
        when(webhookIdempotencyService.acquireLock(PaymentProvider.SEPAY, "evt-new")).thenReturn(true);

        when(transactionTemplate.execute(any(TransactionCallback.class))).thenAnswer(invocation -> {
            TransactionCallback<WebhookEvent> cb = invocation.getArgument(0);
            return cb.doInTransaction(mock(TransactionStatus.class));
        });

        WebhookEvent saved = WebhookEvent.builder()
                .provider(PaymentProvider.SEPAY)
                .eventId("evt-new")
                .status(WebhookEventStatus.PENDING)
                .build();
        saved.setId(77L);
        when(webhookEventRepository.saveAndFlush(any(WebhookEvent.class))).thenReturn(saved);
        when(jobScheduler.enqueue(any(JobLambda.class))).thenReturn(new JobId(UUID.randomUUID()));

        WebhookAckResponse ack = ingestionService.ingest("sepay", "evt-new", "1797404270", "sig", body);

        assertThat(ack.isDuplicate()).isFalse();
        assertThat(ack.getAckStatus()).isEqualTo(WebhookAckStatus.ACCEPTED);
        assertThat(ack.getWebhookEventId()).isEqualTo(77L);
        verify(jobScheduler).enqueue(any(JobLambda.class));
    }
}
