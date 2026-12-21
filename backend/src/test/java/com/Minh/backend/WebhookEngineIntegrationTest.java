package com.Minh.backend;

import com.Minh.backend.config.WebhookProperties;
import com.Minh.backend.entity.Invoice;
import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.InvoiceStatus;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import com.Minh.backend.repository.InvoiceRepository;
import com.Minh.backend.repository.PaymentTransactionRepository;
import com.Minh.backend.repository.WebhookEventRepository;
import com.Minh.backend.service.WebhookIdempotencyService;
import com.Minh.backend.service.WebhookProcessingService;
import com.Minh.backend.util.HmacSignatureUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser(username = "admin", roles = "ADMIN")
class WebhookEngineIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private WebhookEventRepository webhookEventRepository;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    @Autowired
    private WebhookProcessingService webhookProcessingService;

    @Autowired
    private WebhookProperties webhookProperties;

    @MockitoBean
    private WebhookIdempotencyService webhookIdempotencyService;

    private final Set<String> inMemoryRedisKeys = ConcurrentHashMap.newKeySet();

    @BeforeEach
    void setUp() {
        paymentTransactionRepository.deleteAll();
        webhookEventRepository.deleteAll();
        invoiceRepository.deleteAll();
        inMemoryRedisKeys.clear();

        when(webhookIdempotencyService.acquireLock(any(PaymentProvider.class), anyString()))
                .thenAnswer(inv -> {
                    PaymentProvider p = inv.getArgument(0);
                    String id = inv.getArgument(1);
                    return inMemoryRedisKeys.add(p.name() + ":" + id);
                });
        doAnswer(inv -> {
            PaymentProvider p = inv.getArgument(0);
            String id = inv.getArgument(1);
            inMemoryRedisKeys.remove(p.name() + ":" + id);
            return null;
        }).when(webhookIdempotencyService).releaseLock(any(PaymentProvider.class), anyString());
    }

    @Test
    void fullFlow_createInvoice_partialAndOverpaidSettlement_andIdempotency() throws Exception {
        // 1. Create Invoice INV-1000 for 1000.00
        mockMvc.perform(post("/api/v1/invoices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceCode": "INV-1000",
                                  "customerName": "Alice",
                                  "totalAmount": 1000.00
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is(201)))
                .andExpect(jsonPath("$.data.status", is("UNPAID")));

        String secret = webhookProperties.getSecretKeyForProvider("SEPAY");
        String ts = String.valueOf(Instant.now().getEpochSecond());

        // 2. Partial payment 400.00
        String body1 = "{\"invoiceCode\":\"INV-1000\",\"amount\":400.00,\"transactionRef\":\"TX-1\"}";
        String sig1 = HmacSignatureUtil.computeSignatureHex(ts, body1, secret);

        mockMvc.perform(post("/api/v1/webhooks/sepay")
                        .header("X-Event-Id", "evt-int-1")
                        .header("X-Timestamp", ts)
                        .header("X-Signature", sig1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body1))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.ackStatus", is("ACCEPTED")))
                .andExpect(jsonPath("$.data.duplicate", is(false)));

        // Duplicate send of evt-int-1 -> 202 DUPLICATE_IGNORED
        mockMvc.perform(post("/api/v1/webhooks/sepay")
                        .header("X-Event-Id", "evt-int-1")
                        .header("X-Timestamp", ts)
                        .header("X-Signature", sig1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body1))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.ackStatus", is("DUPLICATE_IGNORED")))
                .andExpect(jsonPath("$.data.duplicate", is(true)));

        WebhookEvent event1 = webhookEventRepository.findByProviderAndEventId(PaymentProvider.SEPAY, "evt-int-1")
                .orElseThrow();
        webhookProcessingService.processWebhookEvent(event1.getId());

        Invoice afterPartial = invoiceRepository.findByInvoiceCode("INV-1000").orElseThrow();
        assertThat(afterPartial.getStatus()).isEqualTo(InvoiceStatus.PARTIAL);
        assertThat(afterPartial.getPaidAmount()).isEqualByComparingTo("400.00");
        assertThat(afterPartial.getOverpaidAmount()).isEqualByComparingTo("0.00");

        // 3. Overpayment 750.00 -> total paid 1150.00 -> PAID + overpaidAmount 150.00
        String body2 = "{\"invoiceCode\":\"INV-1000\",\"amount\":750.00,\"transactionRef\":\"TX-2\"}";
        String sig2 = HmacSignatureUtil.computeSignatureHex(ts, body2, secret);

        mockMvc.perform(post("/api/v1/webhooks/sepay")
                        .header("X-Event-Id", "evt-int-2")
                        .header("X-Timestamp", ts)
                        .header("X-Signature", sig2)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body2))
                .andExpect(status().isAccepted());

        WebhookEvent event2 = webhookEventRepository.findByProviderAndEventId(PaymentProvider.SEPAY, "evt-int-2")
                .orElseThrow();
        webhookProcessingService.processWebhookEvent(event2.getId());

        Invoice afterOverpay = invoiceRepository.findByInvoiceCode("INV-1000").orElseThrow();
        assertThat(afterOverpay.getStatus()).isEqualTo(InvoiceStatus.PAID);
        assertThat(afterOverpay.getPaidAmount()).isEqualByComparingTo("1150.00");
        assertThat(afterOverpay.getOverpaidAmount()).isEqualByComparingTo("150.00");
        assertThat(paymentTransactionRepository.findByInvoiceIdOrderByCreatedAtDesc(afterOverpay.getId())).hasSize(2);
    }

    @Test
    void deadLetterAndReplay_succeedsAfterMissingInvoiceIsCreated() throws Exception {
        String secret = webhookProperties.getSecretKeyForProvider("PAYOS");
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String body = "{\"invoiceCode\":\"INV-MISSING\",\"amount\":200.00,\"transactionRef\":\"TX-MISS\"}";
        String sig = HmacSignatureUtil.computeSignatureHex(ts, body, secret);

        mockMvc.perform(post("/api/v1/webhooks/payos")
                        .header("X-Event-Id", "evt-miss-1")
                        .header("X-Timestamp", ts)
                        .header("X-Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted());

        WebhookEvent event = webhookEventRepository.findByProviderAndEventId(PaymentProvider.PAYOS, "evt-miss-1")
                .orElseThrow();
        webhookProcessingService.processWebhookEvent(event.getId());

        WebhookEvent dead = webhookEventRepository.findById(event.getId()).orElseThrow();
        assertThat(dead.getStatus()).isEqualTo(WebhookEventStatus.DEAD_LETTER);
        assertThat(dead.getErrorMessage()).contains("INV-MISSING");

        // Now create the missing invoice and replay
        mockMvc.perform(post("/api/v1/invoices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceCode": "INV-MISSING",
                                  "customerName": "Bob",
                                  "totalAmount": 200.00
                                }
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/admin/webhooks/" + dead.getId() + "/replay"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.status", is("PENDING")));

        webhookProcessingService.processWebhookEvent(dead.getId());

        WebhookEvent replayed = webhookEventRepository.findById(dead.getId()).orElseThrow();
        assertThat(replayed.getStatus()).isEqualTo(WebhookEventStatus.PROCESSED);

        Invoice settled = invoiceRepository.findByInvoiceCode("INV-MISSING").orElseThrow();
        assertThat(settled.getStatus()).isEqualTo(InvoiceStatus.PAID);
        assertThat(settled.getPaidAmount()).isEqualByComparingTo(new BigDecimal("200.00"));
    }

    @Test
    void simulatorAndSecurity_rejectsInvalidSignatureAndDetectsDuplicates() throws Exception {
        // Invalid signature via simulator -> attempt httpStatus 401
        mockMvc.perform(post("/api/v1/simulator/sign-and-send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "provider": "SEPAY",
                                  "eventId": "evt-sim-bad",
                                  "invoiceCode": "INV-ANY",
                                  "amount": 50000,
                                  "invalidSignature": true,
                                  "expiredTimestamp": false,
                                  "sendCount": 1
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attempts", hasSize(1)))
                .andExpect(jsonPath("$.data.attempts[0].httpStatus", is(401)));

        // Valid sendCount=2 -> attempt 1 ACCEPTED, attempt 2 DUPLICATE_IGNORED
        mockMvc.perform(post("/api/v1/simulator/sign-and-send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "provider": "SEPAY",
                                  "eventId": "evt-sim-dup",
                                  "invoiceCode": "INV-ANY",
                                  "amount": 50000,
                                  "invalidSignature": false,
                                  "expiredTimestamp": false,
                                  "sendCount": 2
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attempts", hasSize(2)))
                .andExpect(jsonPath("$.data.attempts[0].ackStatus", is("ACCEPTED")))
                .andExpect(jsonPath("$.data.attempts[0].duplicate", is(false)))
                .andExpect(jsonPath("$.data.attempts[1].ackStatus", is("DUPLICATE_IGNORED")))
                .andExpect(jsonPath("$.data.attempts[1].duplicate", is(true)));

        // Verify admin audit endpoint returns the stored event
        mockMvc.perform(get("/api/v1/admin/webhooks?status=PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].eventId", is("evt-sim-dup")));
    }

    @Test
    void businessException_isHandledByGlobalExceptionHandlerAndReturns400() throws Exception {
        mockMvc.perform(post("/api/v1/invoices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceCode": "INV-DUP-CHECK",
                                  "customerName": "Alice",
                                  "totalAmount": 100000.00
                                }
                                """))
                .andExpect(status().isCreated());

        // Second create with same invoiceCode throws BusinessException -> must return 400 with message
        mockMvc.perform(post("/api/v1/invoices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceCode": "INV-DUP-CHECK",
                                  "customerName": "Alice",
                                  "totalAmount": 100000.00
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.message", is("Invoice code already exists: INV-DUP-CHECK")))
                .andExpect(jsonPath("$.data").doesNotExist());
    }
}
