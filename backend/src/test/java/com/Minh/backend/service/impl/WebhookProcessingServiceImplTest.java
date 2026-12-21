package com.Minh.backend.service.impl;

import com.Minh.backend.entity.Invoice;
import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.InvoiceStatus;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import com.Minh.backend.repository.InvoiceRepository;
import com.Minh.backend.repository.PaymentTransactionRepository;
import com.Minh.backend.repository.WebhookEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebhookProcessingServiceImplTest {

    @Mock
    private WebhookEventRepository webhookEventRepository;
    @Mock
    private InvoiceRepository invoiceRepository;
    @Mock
    private PaymentTransactionRepository paymentTransactionRepository;
    @Mock
    private TransactionTemplate transactionTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private WebhookProcessingServiceImpl processingService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-16T07:00:00Z"), ZoneOffset.UTC);
        processingService = new WebhookProcessingServiceImpl(
                webhookEventRepository,
                invoiceRepository,
                paymentTransactionRepository,
                objectMapper,
                transactionTemplate,
                fixedClock
        );

        when(transactionTemplate.execute(any(TransactionCallback.class))).thenAnswer(inv -> {
            TransactionCallback<Object> cb = inv.getArgument(0);
            return cb.doInTransaction(mock(TransactionStatus.class));
        });
        doAnswer(inv -> {
            Consumer<TransactionStatus> consumer = inv.getArgument(0);
            consumer.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
    }

    @Test
    void processWebhookEvent_movesToDeadLetterWithoutRethrowWhenInvoiceCancelled() throws Exception {
        WebhookEvent event = WebhookEvent.builder()
                .provider(PaymentProvider.SEPAY)
                .eventId("evt-cancel")
                .rawPayload(objectMapper.readTree("{\"invoiceCode\":\"INV-C\",\"amount\":100.00}"))
                .signature("sig")
                .eventTimestamp(1797404270L)
                .status(WebhookEventStatus.PENDING)
                .retryCount(0)
                .build();
        event.setId(1L);

        Invoice cancelledInvoice = Invoice.builder()
                .invoiceCode("INV-C")
                .customerName("Customer")
                .totalAmount(new BigDecimal("100.00"))
                .paidAmount(BigDecimal.ZERO)
                .overpaidAmount(BigDecimal.ZERO)
                .status(InvoiceStatus.CANCELLED)
                .version(0L)
                .build();

        when(webhookEventRepository.findById(1L)).thenReturn(Optional.of(event));
        when(webhookEventRepository.save(any(WebhookEvent.class))).thenAnswer(inv -> inv.getArgument(0));
        when(paymentTransactionRepository.existsByWebhookEventId(1L)).thenReturn(false);
        when(invoiceRepository.findByInvoiceCode("INV-C")).thenReturn(Optional.of(cancelledInvoice));

        processingService.processWebhookEvent(1L);

        assertThat(event.getStatus()).isEqualTo(WebhookEventStatus.DEAD_LETTER);
        assertThat(event.getErrorMessage()).contains("cancelled");
        verify(paymentTransactionRepository, never()).save(any());
    }

    @Test
    void processWebhookEvent_incrementsRetryCountAndRethrowsOnOptimisticLock() throws Exception {
        WebhookEvent event = WebhookEvent.builder()
                .provider(PaymentProvider.SEPAY)
                .eventId("evt-lock")
                .rawPayload(objectMapper.readTree("{\"invoiceCode\":\"INV-L\",\"amount\":100.00}"))
                .signature("sig")
                .eventTimestamp(1797404270L)
                .status(WebhookEventStatus.PENDING)
                .retryCount(0)
                .build();
        event.setId(2L);

        Invoice invoice = Invoice.builder()
                .invoiceCode("INV-L")
                .customerName("Customer")
                .totalAmount(new BigDecimal("200.00"))
                .paidAmount(BigDecimal.ZERO)
                .overpaidAmount(BigDecimal.ZERO)
                .status(InvoiceStatus.UNPAID)
                .version(0L)
                .build();

        when(webhookEventRepository.findById(2L)).thenReturn(Optional.of(event));
        when(webhookEventRepository.save(any(WebhookEvent.class))).thenAnswer(inv -> inv.getArgument(0));
        when(paymentTransactionRepository.existsByWebhookEventId(2L)).thenReturn(false);
        when(invoiceRepository.findByInvoiceCode("INV-L")).thenReturn(Optional.of(invoice));
        when(invoiceRepository.saveAndFlush(any(Invoice.class)))
                .thenThrow(new OptimisticLockingFailureException("Version conflict"));

        assertThatThrownBy(() -> processingService.processWebhookEvent(2L))
                .isInstanceOf(OptimisticLockingFailureException.class);

        assertThat(event.getRetryCount()).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(WebhookEventStatus.PROCESSING);
    }

    @Test
    void processWebhookEvent_marksDeadLetterWhenMaxRetriesExceeded() throws Exception {
        WebhookEvent event = WebhookEvent.builder()
                .provider(PaymentProvider.SEPAY)
                .eventId("evt-max")
                .rawPayload(objectMapper.readTree("{\"invoiceCode\":\"INV-M\",\"amount\":100.00}"))
                .signature("sig")
                .eventTimestamp(1797404270L)
                .status(WebhookEventStatus.PROCESSING)
                .retryCount(5)
                .build();
        event.setId(3L);

        Invoice invoice = Invoice.builder()
                .invoiceCode("INV-M")
                .customerName("Customer")
                .totalAmount(new BigDecimal("200.00"))
                .paidAmount(BigDecimal.ZERO)
                .overpaidAmount(BigDecimal.ZERO)
                .status(InvoiceStatus.UNPAID)
                .version(0L)
                .build();

        when(webhookEventRepository.findById(3L)).thenReturn(Optional.of(event));
        when(webhookEventRepository.save(any(WebhookEvent.class))).thenAnswer(inv -> inv.getArgument(0));
        when(paymentTransactionRepository.existsByWebhookEventId(3L)).thenReturn(false);
        when(invoiceRepository.findByInvoiceCode("INV-M")).thenReturn(Optional.of(invoice));
        when(invoiceRepository.saveAndFlush(any(Invoice.class)))
                .thenThrow(new OptimisticLockingFailureException("Version conflict"));

        assertThatThrownBy(() -> processingService.processWebhookEvent(3L))
                .isInstanceOf(OptimisticLockingFailureException.class);

        assertThat(event.getRetryCount()).isEqualTo(6);
        assertThat(event.getStatus()).isEqualTo(WebhookEventStatus.DEAD_LETTER);
        assertThat(event.getErrorMessage()).contains("Max retries exceeded");
    }
}
