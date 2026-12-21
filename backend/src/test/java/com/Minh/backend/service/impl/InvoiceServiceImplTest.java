package com.Minh.backend.service.impl;

import com.Minh.backend.dto.request.CreateInvoiceRequest;
import com.Minh.backend.dto.response.InvoiceResponse;
import com.Minh.backend.dto.response.PaymentTransactionResponse;
import com.Minh.backend.entity.Invoice;
import com.Minh.backend.entity.PaymentTransaction;
import com.Minh.backend.entity.User;
import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.InvoiceStatus;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.exception.ResourceNotFoundException;
import com.Minh.backend.mapper.InvoiceMapper;
import com.Minh.backend.mapper.PaymentTransactionMapper;
import com.Minh.backend.repository.InvoiceRepository;
import com.Minh.backend.repository.PaymentTransactionRepository;
import com.Minh.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InvoiceServiceImplTest {

    @Mock
    private InvoiceRepository invoiceRepository;

    @Mock
    private PaymentTransactionRepository paymentTransactionRepository;

    @Mock
    private UserRepository userRepository;

    private InvoiceServiceImpl invoiceService;

    @BeforeEach
    void setUp() {
        invoiceService = new InvoiceServiceImpl(
                invoiceRepository,
                paymentTransactionRepository,
                userRepository,
                new InvoiceMapper(),
                new PaymentTransactionMapper()
        );
    }

    @Test
    void createInvoice_savesWithUnpaidStatusAndZeroPaidAmounts() {
        CreateInvoiceRequest request = CreateInvoiceRequest.builder()
                .invoiceCode("INV-100")
                .customerName("Nguyen Van A")
                .totalAmount(new BigDecimal("250000.5"))
                .build();

        when(invoiceRepository.existsByInvoiceCode("INV-100")).thenReturn(false);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice entity = invocation.getArgument(0);
            entity.setId(1L);
            entity.setVersion(0L);
            return entity;
        });

        InvoiceResponse response = invoiceService.createInvoice(request);

        assertThat(response.getId()).isEqualTo(1L);
        assertThat(response.getInvoiceCode()).isEqualTo("INV-100");
        assertThat(response.getTotalAmount()).isEqualByComparingTo("250000.50");
        assertThat(response.getPaidAmount()).isEqualByComparingTo("0.00");
        assertThat(response.getOverpaidAmount()).isEqualByComparingTo("0.00");
        assertThat(response.getStatus()).isEqualTo(InvoiceStatus.UNPAID);
    }

    @Test
    void createInvoice_throwsBusinessExceptionWhenCodeAlreadyExists() {
        CreateInvoiceRequest request = CreateInvoiceRequest.builder()
                .invoiceCode("INV-DUP")
                .customerName("Test")
                .totalAmount(new BigDecimal("10000"))
                .build();

        when(invoiceRepository.existsByInvoiceCode("INV-DUP")).thenReturn(true);

        assertThatThrownBy(() -> invoiceService.createInvoice(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("INV-DUP");
    }

    @Test
    void getInvoiceTransactions_returnsMappedListWhenInvoiceExists() {
        Invoice invoice = Invoice.builder().invoiceCode("INV-1").build();
        invoice.setId(5L);
        WebhookEvent event = WebhookEvent.builder().eventId("evt-1").build();
        event.setId(9L);

        PaymentTransaction tx = PaymentTransaction.builder()
                .invoice(invoice)
                .webhookEvent(event)
                .provider(PaymentProvider.SEPAY)
                .externalTxRef("FT-001")
                .amount(new BigDecimal("400000.00"))
                .balanceAfter(new BigDecimal("400000.00"))
                .build();
        tx.setId(12L);
        tx.setCreatedAt(Instant.parse("2026-12-18T08:00:00Z"));

        when(invoiceRepository.findById(5L)).thenReturn(Optional.of(invoice));
        when(paymentTransactionRepository.findByInvoiceIdOrderByCreatedAtDesc(5L)).thenReturn(List.of(tx));

        List<PaymentTransactionResponse> result = invoiceService.getInvoiceTransactions(5L, "admin", true);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().getId()).isEqualTo(12L);
        assertThat(result.getFirst().getInvoiceId()).isEqualTo(5L);
        assertThat(result.getFirst().getWebhookEventId()).isEqualTo(9L);
        assertThat(result.getFirst().getProvider()).isEqualTo(PaymentProvider.SEPAY);
        assertThat(result.getFirst().getAmount()).isEqualByComparingTo("400000.00");
    }

    @Test
    void getInvoiceTransactions_throws404WhenInvoiceNotFound() {
        when(invoiceRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> invoiceService.getInvoiceTransactions(404L, "admin", true))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getInvoiceTransactions_throwsForbiddenWhenUserDoesNotOwnInvoice() {
        User owner = User.builder().username("alice").build();
        Invoice invoice = Invoice.builder().invoiceCode("INV-1").user(owner).build();
        invoice.setId(5L);

        when(invoiceRepository.findById(5L)).thenReturn(Optional.of(invoice));

        assertThatThrownBy(() -> invoiceService.getInvoiceTransactions(5L, "bob", false))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void cancelInvoice_cancelsUnpaidInvoiceAndRejectsOtherStatuses() {
        Invoice unpaid = Invoice.builder()
                .invoiceCode("INV-UNPAID")
                .customerName("Alice")
                .totalAmount(new BigDecimal("100000.00"))
                .status(InvoiceStatus.UNPAID)
                .build();
        unpaid.setId(1L);

        when(invoiceRepository.findById(1L)).thenReturn(Optional.of(unpaid));
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(inv -> inv.getArgument(0));

        InvoiceResponse cancelled = invoiceService.cancelInvoice(1L, "admin", true);
        assertThat(cancelled.getStatus()).isEqualTo(InvoiceStatus.CANCELLED);

        Invoice partial = Invoice.builder().status(InvoiceStatus.PARTIAL).build();
        partial.setId(2L);
        when(invoiceRepository.findById(2L)).thenReturn(Optional.of(partial));

        assertThatThrownBy(() -> invoiceService.cancelInvoice(2L, "admin", true))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("UNPAID");
    }
}
