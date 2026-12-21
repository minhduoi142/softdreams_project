package com.Minh.backend.service.impl;

import com.Minh.backend.config.WebhookProperties;
import com.Minh.backend.dto.request.CheckoutPayRequest;
import com.Minh.backend.dto.request.CreatePackageOrderRequest;
import com.Minh.backend.dto.response.CheckoutPayResponse;
import com.Minh.backend.dto.response.EasyBooksPackageResponse;
import com.Minh.backend.dto.response.InvoiceResponse;
import com.Minh.backend.dto.response.WebhookAckResponse;
import com.Minh.backend.entity.Invoice;
import com.Minh.backend.entity.User;
import com.Minh.backend.entity.enums.InvoiceStatus;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookAckStatus;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.mapper.InvoiceMapper;
import com.Minh.backend.repository.InvoiceRepository;
import com.Minh.backend.repository.UserRepository;
import com.Minh.backend.service.WebhookIngestionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CheckoutServiceImplTest {

    @Mock
    private InvoiceRepository invoiceRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private WebhookIngestionService webhookIngestionService;

    private CheckoutServiceImpl checkoutService;
    private User customer;

    @BeforeEach
    void setUp() {
        WebhookProperties.ProviderProperties sepayProps = new WebhookProperties.ProviderProperties();
        sepayProps.setSecretKey("sepay-dev-secret-key-change-me");
        WebhookProperties.ProviderProperties payosProps = new WebhookProperties.ProviderProperties();
        payosProps.setSecretKey("payos-dev-secret-key-change-me");

        WebhookProperties webhookProperties = new WebhookProperties();
        webhookProperties.getProviders().put("sepay", sepayProps);
        webhookProperties.getProviders().put("payos", payosProps);

        Clock clock = Clock.fixed(Instant.parse("2026-12-18T10:00:00Z"), ZoneOffset.UTC);

        checkoutService = new CheckoutServiceImpl(
                invoiceRepository,
                userRepository,
                new InvoiceMapper(),
                webhookIngestionService,
                webhookProperties,
                new ObjectMapper(),
                clock
        );

        customer = User.builder()
                .username("user")
                .fullName("EasyBooks Customer")
                .role("ROLE_USER")
                .build();
        customer.setId(2L);
    }

    @Test
    void getPackages_returnsAllFourEasyBooksPackages() {
        List<EasyBooksPackageResponse> packages = checkoutService.getPackages();

        assertThat(packages).hasSize(4);
        assertThat(packages).extracting(EasyBooksPackageResponse::getCode)
                .containsExactly("EASYBOOKS_HKD", "EASYBOOKS_STARTER", "EASYBOOKS_PRO", "EASYBOOKS_ENTERPRISE");
    }

    @Test
    void createPackageOrder_assignsPackagePriceAndOwner() {
        CreatePackageOrderRequest req = new CreatePackageOrderRequest();
        req.setPackageCode("EASYBOOKS_PRO");
        req.setCustomerName("Cong ty TNHH Softdreams Test");

        when(userRepository.findByUsername("user")).thenReturn(Optional.of(customer));
        when(invoiceRepository.existsByInvoiceCode(anyString())).thenReturn(false);
        when(invoiceRepository.save(any(Invoice.class))).thenAnswer(inv -> {
            Invoice entity = inv.getArgument(0);
            entity.setId(10L);
            entity.setVersion(0L);
            return entity;
        });

        InvoiceResponse res = checkoutService.createPackageOrder("user", req);

        assertThat(res.getInvoiceCode()).startsWith("EB-");
        assertThat(res.getServicePackageCode()).isEqualTo("EASYBOOKS_PRO");
        assertThat(res.getServicePackageName()).isEqualTo("EasyBooks Doanh Nghiệp Pro");
        assertThat(res.getTotalAmount()).isEqualByComparingTo("3000000.00");
        assertThat(res.getOwnerUsername()).isEqualTo("user");
        assertThat(res.getStatus()).isEqualTo(InvoiceStatus.UNPAID);
    }

    @Test
    void payOrder_signsHmacAndDispatchesWebhookForRemainingAmount() {
        Invoice invoice = Invoice.builder()
                .invoiceCode("EB-12345678")
                .customerName("Customer")
                .user(customer)
                .totalAmount(new BigDecimal("1500000.00"))
                .paidAmount(new BigDecimal("500000.00"))
                .status(InvoiceStatus.PARTIAL)
                .build();
        invoice.setId(20L);

        when(invoiceRepository.findByIdWithUser(20L)).thenReturn(Optional.of(invoice));
        when(webhookIngestionService.ingest(
                eq("SEPAY"),
                anyString(),
                anyString(),
                anyString(),
                anyString()
        )).thenReturn(WebhookAckResponse.builder()
                .eventId("evt_eb_1")
                .provider(PaymentProvider.SEPAY)
                .ackStatus(WebhookAckStatus.ACCEPTED)
                .duplicate(false)
                .build());

        CheckoutPayRequest req = new CheckoutPayRequest();
        req.setProvider(PaymentProvider.SEPAY);

        CheckoutPayResponse res = checkoutService.payOrder("user", false, 20L, req);

        assertThat(res.getAmount()).isEqualByComparingTo("1000000.00");
        assertThat(res.getAckStatus()).isEqualTo(WebhookAckStatus.ACCEPTED);
        assertThat(res.getEventId()).startsWith("evt_eb_");
        verify(webhookIngestionService).ingest(
                eq("SEPAY"),
                anyString(),
                eq(String.valueOf(Instant.parse("2026-12-18T10:00:00Z").getEpochSecond())),
                anyString(),
                anyString()
        );
    }

    @Test
    void payOrder_rejectsNonOwnerUserWithForbidden() {
        Invoice invoice = Invoice.builder()
                .invoiceCode("EB-OWNER1")
                .user(customer)
                .totalAmount(new BigDecimal("500000.00"))
                .paidAmount(BigDecimal.ZERO)
                .status(InvoiceStatus.UNPAID)
                .build();
        invoice.setId(30L);

        when(invoiceRepository.findByIdWithUser(30L)).thenReturn(Optional.of(invoice));

        CheckoutPayRequest req = new CheckoutPayRequest();
        req.setProvider(PaymentProvider.PAYOS);

        assertThatThrownBy(() -> checkoutService.payOrder("other_user", false, 30L, req))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }
}
