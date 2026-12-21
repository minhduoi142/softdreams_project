package com.Minh.backend;

import com.Minh.backend.config.WebhookProperties;
import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.repository.InvoiceRepository;
import com.Minh.backend.repository.PaymentTransactionRepository;
import com.Minh.backend.repository.WebhookEventRepository;
import com.Minh.backend.service.WebhookIdempotencyService;
import com.Minh.backend.service.WebhookProcessingService;
import com.Minh.backend.util.HmacSignatureUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser(username = "admin", roles = "ADMIN")
class InvoiceLifecycleAndSummaryIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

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

    private final Set<String> keys = ConcurrentHashMap.newKeySet();

    @BeforeEach
    void setUp() {
        paymentTransactionRepository.deleteAll();
        webhookEventRepository.deleteAll();
        invoiceRepository.deleteAll();
        keys.clear();

        when(webhookIdempotencyService.acquireLock(any(PaymentProvider.class), anyString()))
                .thenAnswer(inv -> keys.add(inv.getArgument(0).toString() + ":" + inv.getArgument(1)));
    }

    @Test
    void invoiceTransactions_cancelAndDashboardSummary_endToEnd() throws Exception {
        // 1. Tạo 2 hóa đơn mẫu
        long invoice1Id = createInvoice("INV-LIFE-1", "1000.00");
        long invoice2Id = createInvoice("INV-LIFE-2", "500.00");

        // 2. Hủy hóa đơn 2 (UNPAID -> CANCELLED)
        mockMvc.perform(patch("/api/v1/invoices/" + invoice2Id + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status", is("CANCELLED")));

        // Hủy lại hóa đơn đã CANCELLED -> 400
        mockMvc.perform(patch("/api/v1/invoices/" + invoice2Id + "/cancel"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)));

        // 3. Thanh toán hóa đơn 1 qua 2 webhook (400k + 750k -> overpaid 150k)
        ingestAndProcess("evt-life-1", "INV-LIFE-1", "400.00", "FT-1");
        ingestAndProcess("evt-life-2", "INV-LIFE-1", "750.00", "FT-2");

        // Không cho phép hủy hóa đơn đã PAID -> 400
        mockMvc.perform(patch("/api/v1/invoices/" + invoice1Id + "/cancel"))
                .andExpect(status().isBadRequest());

        // 4. Bắn webhook vào hóa đơn 2 đã CANCELLED -> rơi vào DEAD_LETTER
        ingestAndProcess("evt-life-cancel", "INV-LIFE-2", "500.00", "FT-3");

        // 5. Kiểm tra API lịch sử giao dịch của hóa đơn 1
        mockMvc.perform(get("/api/v1/invoices/" + invoice1Id + "/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].invoiceId", is((int) invoice1Id)));

        mockMvc.perform(get("/api/v1/invoices/999999/transactions"))
                .andExpect(status().isNotFound());

        // 6. Kiểm tra API Dashboard Summary KPIs
        mockMvc.perform(get("/api/v1/admin/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalInvoices", is(2)))
                .andExpect(jsonPath("$.data.paidInvoices", is(1)))
                .andExpect(jsonPath("$.data.cancelledInvoices", is(1)))
                .andExpect(jsonPath("$.data.totalCollectedAmount", is(1150.0)))
                .andExpect(jsonPath("$.data.totalOverpaidAmount", is(150.0)))
                .andExpect(jsonPath("$.data.totalWebhookEvents", is(3)))
                .andExpect(jsonPath("$.data.processedWebhooks", is(2)))
                .andExpect(jsonPath("$.data.deadLetterWebhooks", is(1)))
                .andExpect(jsonPath("$.data.pendingWebhooks", is(0)));
    }

    private long createInvoice(String code, String amount) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/invoices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {
                                  "invoiceCode": "%s",
                                  "customerName": "Lifecycle Tester",
                                  "totalAmount": %s
                                }
                                """, code, amount)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return node.path("data").path("id").asLong();
    }

    private void ingestAndProcess(String eventId, String invoiceCode, String amount, String txRef) throws Exception {
        String secret = webhookProperties.getSecretKeyForProvider("SEPAY");
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String body = String.format(
                "{\"invoiceCode\":\"%s\",\"amount\":%s,\"transactionRef\":\"%s\"}",
                invoiceCode, amount, txRef
        );
        String sig = HmacSignatureUtil.computeSignatureHex(ts, body, secret);

        mockMvc.perform(post("/api/v1/webhooks/sepay")
                        .header("X-Event-Id", eventId)
                        .header("X-Timestamp", ts)
                        .header("X-Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted());

        WebhookEvent saved = webhookEventRepository.findByProviderAndEventId(PaymentProvider.SEPAY, eventId)
                .orElseThrow();
        webhookProcessingService.processWebhookEvent(saved.getId());
    }
}
