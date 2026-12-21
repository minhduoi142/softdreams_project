package com.Minh.backend.service.impl;

import com.Minh.backend.dto.request.PageRequestDTO;
import com.Minh.backend.dto.request.WebhookFilterRequest;
import com.Minh.backend.dto.response.DashboardSummaryResponse;
import com.Minh.backend.dto.response.PageResponse;
import com.Minh.backend.dto.response.WebhookEventResponse;
import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.InvoiceStatus;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.exception.ResourceNotFoundException;
import com.Minh.backend.mapper.WebhookEventMapper;
import com.Minh.backend.repository.InvoiceRepository;
import com.Minh.backend.repository.WebhookEventRepository;
import com.Minh.backend.service.WebhookProcessingService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jobrunr.jobs.JobId;
import org.jobrunr.jobs.lambdas.JobLambda;
import org.jobrunr.scheduling.JobScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebhookAdminServiceImplTest {

    @Mock
    private WebhookEventRepository webhookEventRepository;
    @Mock
    private InvoiceRepository invoiceRepository;
    @Mock
    private WebhookProcessingService webhookProcessingService;
    @Mock
    private JobScheduler jobScheduler;

    private WebhookAdminServiceImpl webhookAdminService;

    @BeforeEach
    void setUp() {
        webhookAdminService = new WebhookAdminServiceImpl(
                webhookEventRepository,
                invoiceRepository,
                new WebhookEventMapper(),
                webhookProcessingService,
                jobScheduler
        );
    }

    @Test
    void replayWebhook_resetsDeadLetterEventToPendingAndRequeues() throws Exception {
        WebhookEvent deadEvent = WebhookEvent.builder()
                .provider(PaymentProvider.SEPAY)
                .eventId("evt-dead")
                .rawPayload(new ObjectMapper().readTree("{\"invoiceCode\":\"INV-1\",\"amount\":1000}"))
                .signature("sig")
                .eventTimestamp(1797404270L)
                .status(WebhookEventStatus.DEAD_LETTER)
                .retryCount(3)
                .errorMessage("Invoice not found")
                .processedAt(Instant.now())
                .build();
        deadEvent.setId(10L);

        when(webhookEventRepository.findById(10L)).thenReturn(Optional.of(deadEvent));
        when(jobScheduler.enqueue(any(JobLambda.class))).thenReturn(new JobId(UUID.randomUUID()));
        when(webhookEventRepository.save(any(WebhookEvent.class))).thenAnswer(inv -> inv.getArgument(0));

        WebhookEventResponse response = webhookAdminService.replayWebhook(10L);

        assertThat(response.getStatus()).isEqualTo(WebhookEventStatus.PENDING);
        assertThat(response.getRetryCount()).isZero();
        assertThat(response.getErrorMessage()).isNull();
        assertThat(response.getProcessedAt()).isNull();
        verify(jobScheduler).enqueue(any(JobLambda.class));
    }

    @Test
    void replayWebhook_rejectsNonDeadLetterEvent() {
        WebhookEvent processed = WebhookEvent.builder()
                .status(WebhookEventStatus.PROCESSED)
                .build();
        processed.setId(11L);
        when(webhookEventRepository.findById(11L)).thenReturn(Optional.of(processed));

        assertThatThrownBy(() -> webhookAdminService.replayWebhook(11L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("DEAD_LETTER");
    }

    @Test
    void getWebhooks_delegatesToCustomSearchDynamicAndMapsToResponse() throws Exception {
        WebhookEvent event = WebhookEvent.builder()
                .provider(PaymentProvider.SEPAY)
                .eventId("evt-1")
                .rawPayload(new ObjectMapper().readTree("{\"invoiceCode\":\"INV-1\",\"amount\":1000}"))
                .signature("sig")
                .eventTimestamp(1797404270L)
                .status(WebhookEventStatus.DEAD_LETTER)
                .build();
        event.setId(1L);

        WebhookFilterRequest filter = WebhookFilterRequest.builder()
                .status(WebhookEventStatus.DEAD_LETTER)
                .provider(PaymentProvider.SEPAY)
                .eventId("evt-1")
                .build();
        PageRequestDTO pageRequest = new PageRequestDTO();
        Page<WebhookEvent> entityPage = new PageImpl<>(List.of(event), pageRequest.toPageable(), 1);

        when(webhookEventRepository.searchDynamic(eq(filter), any(Pageable.class))).thenReturn(entityPage);

        PageResponse<WebhookEventResponse> result = webhookAdminService.getWebhooks(filter, pageRequest);

        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().getFirst().getEventId()).isEqualTo("evt-1");
        verify(webhookEventRepository).searchDynamic(eq(filter), any(Pageable.class));
    }

    @Test
    void getWebhooks_throwsBusinessExceptionWhenFromDateIsAfterToDate() {
        WebhookFilterRequest invalidFilter = WebhookFilterRequest.builder()
                .fromDate(Instant.parse("2026-12-17T10:00:00Z"))
                .toDate(Instant.parse("2026-12-16T10:00:00Z"))
                .build();

        assertThatThrownBy(() -> webhookAdminService.getWebhooks(invalidFilter, new PageRequestDTO()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("fromDate");
        verify(webhookEventRepository, never()).searchDynamic(any(), any());
    }

    @Test
    void getDashboardSummary_aggregatesCountsAndAmounts() {
        when(invoiceRepository.countByStatus(InvoiceStatus.UNPAID)).thenReturn(2L);
        when(invoiceRepository.countByStatus(InvoiceStatus.PARTIAL)).thenReturn(1L);
        when(invoiceRepository.countByStatus(InvoiceStatus.PAID)).thenReturn(3L);
        when(invoiceRepository.countByStatus(InvoiceStatus.CANCELLED)).thenReturn(1L);
        when(invoiceRepository.sumPaidAmount()).thenReturn(new BigDecimal("1500000"));
        when(invoiceRepository.sumOverpaidAmount()).thenReturn(new BigDecimal("50000"));
        when(webhookEventRepository.countByStatus(WebhookEventStatus.PROCESSED)).thenReturn(5L);
        when(webhookEventRepository.countByStatus(WebhookEventStatus.DEAD_LETTER)).thenReturn(2L);
        when(webhookEventRepository.countByStatus(WebhookEventStatus.PENDING)).thenReturn(1L);
        when(webhookEventRepository.countByStatus(WebhookEventStatus.PROCESSING)).thenReturn(1L);

        DashboardSummaryResponse summary = webhookAdminService.getDashboardSummary();

        assertThat(summary.getTotalInvoices()).isEqualTo(7L);
        assertThat(summary.getPaidInvoices()).isEqualTo(3L);
        assertThat(summary.getTotalCollectedAmount()).isEqualByComparingTo("1500000.00");
        assertThat(summary.getTotalOverpaidAmount()).isEqualByComparingTo("50000.00");
        assertThat(summary.getTotalWebhookEvents()).isEqualTo(9L);
        assertThat(summary.getProcessedWebhooks()).isEqualTo(5L);
        assertThat(summary.getDeadLetterWebhooks()).isEqualTo(2L);
        assertThat(summary.getPendingWebhooks()).isEqualTo(2L);
    }

    @Test
    void replayWebhook_throws404WhenNotFound() {
        when(webhookEventRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> webhookAdminService.replayWebhook(999L))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
