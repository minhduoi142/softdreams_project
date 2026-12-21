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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser(username = "admin", roles = "ADMIN")
class WebhookResilienceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private WebhookProperties webhookProperties;

    @Autowired
    private WebhookEventRepository webhookEventRepository;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    @Autowired
    private WebhookProcessingService webhookProcessingService;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @MockitoBean
    private WebhookIdempotencyService webhookIdempotencyService;

    private static final AtomicInteger REMAINING_TRANSIENT_FAILURES = new AtomicInteger(0);

    private final Set<String> inMemoryRedisKeys = ConcurrentHashMap.newKeySet();

    @TestConfiguration
    static class FaultInjectionConfig {
        @Bean
        static BeanPostProcessor invoiceRepoFaultInjector() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                    if (bean instanceof InvoiceRepository target) {
                        return Proxy.newProxyInstance(
                                InvoiceRepository.class.getClassLoader(),
                                new Class<?>[]{InvoiceRepository.class},
                                (proxy, method, args) -> {
                                    if ("saveAndFlush".equals(method.getName())
                                            && REMAINING_TRANSIENT_FAILURES.getAndUpdate(v -> Math.max(0, v - 1)) > 0) {
                                        throw new OptimisticLockingFailureException("Simulated transient lock conflict");
                                    }
                                    try {
                                        return method.invoke(target, args);
                                    } catch (java.lang.reflect.InvocationTargetException ex) {
                                        throw ex.getTargetException();
                                    }
                                }
                        );
                    }
                    return bean;
                }
            };
        }
    }

    @BeforeEach
    void setUp() {
        REMAINING_TRANSIENT_FAILURES.set(0);
        paymentTransactionRepository.deleteAll();
        webhookEventRepository.deleteAll();
        invoiceRepository.deleteAll();
        inMemoryRedisKeys.clear();

        when(webhookIdempotencyService.acquireLock(any(PaymentProvider.class), anyString()))
                .thenAnswer(inv -> {
                    PaymentProvider provider = inv.getArgument(0);
                    String eventId = inv.getArgument(1);
                    return inMemoryRedisKeys.add(provider.name() + ":" + eventId);
                });
        doAnswer(inv -> {
            PaymentProvider provider = inv.getArgument(0);
            String eventId = inv.getArgument(1);
            inMemoryRedisKeys.remove(provider.name() + ":" + eventId);
            return null;
        }).when(webhookIdempotencyService).releaseLock(any(PaymentProvider.class), anyString());
    }

    /**
     * Case 4: 20 threads bắn đồng thời cùng 1 X-Event-Id -> đúng 1 ACCEPTED, 19 DUPLICATE_IGNORED, chỉ 1 giao dịch.
     */
    @Test
    void concurrency20Threads_sameEventId_acceptsOnlyOnceAndSettlesOnce() throws Exception {
        createSampleInvoice("INV-CONC-20", "1000.00");

        String secret = webhookProperties.getSecretKeyForProvider("SEPAY");
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String body = "{\"invoiceCode\":\"INV-CONC-20\",\"amount\":300.00,\"transactionRef\":\"TX-CONC\"}";
        String sig = HmacSignatureUtil.computeSignatureHex(ts, body, secret);

        int threadCount = 20;
        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        List<Future<Boolean>> futures = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            futures.add(executor.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                MvcResult result = mockMvc.perform(post("/api/v1/webhooks/sepay")
                                .header("X-Event-Id", "evt-conc-20")
                                .header("X-Timestamp", ts)
                                .header("X-Signature", sig)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andExpect(status().isAccepted())
                        .andReturn();

                JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
                return root.path("data").path("duplicate").asBoolean();
            }));
        }

        startGate.countDown();

        int acceptedCount = 0;
        int duplicateCount = 0;
        for (Future<Boolean> future : futures) {
            boolean isDuplicate = future.get(10, TimeUnit.SECONDS);
            if (isDuplicate) {
                duplicateCount++;
            } else {
                acceptedCount++;
            }
        }
        executor.shutdown();

        assertThat(acceptedCount).isEqualTo(1);
        assertThat(duplicateCount).isEqualTo(19);
        assertThat(webhookEventRepository.count()).isEqualTo(1L);

        WebhookEvent event = webhookEventRepository.findByProviderAndEventId(PaymentProvider.SEPAY, "evt-conc-20")
                .orElseThrow();
        webhookProcessingService.processWebhookEvent(event.getId());

        Invoice settled = invoiceRepository.findByInvoiceCode("INV-CONC-20").orElseThrow();
        assertThat(settled.getPaidAmount()).isEqualByComparingTo("300.00");
        assertThat(settled.getStatus()).isEqualTo(InvoiceStatus.PARTIAL);
        assertThat(paymentTransactionRepository.count()).isEqualTo(1L);
    }

    /**
     * Case 5: Optimistic Lock (@Version) — 2 event hợp lệ (400k + 600k) xử lý đồng thời vào cùng 1 hóa đơn 1.000k.
     * Nếu 1 thread đụng OptimisticLockingFailureException -> retry như JobRunr, tổng paid_amount đạt đủ 1.000k.
     */
    @Test
    void optimisticLock_concurrentSettlements_noLostUpdateAfterRetry() throws Exception {
        createSampleInvoice("INV-OPT-LOCK", "1000.00");

        Long event1Id = ingestValidWebhook("evt-opt-1", "INV-OPT-LOCK", "400.00", "TX-OPT-1");
        Long event2Id = ingestValidWebhook("evt-opt-2", "INV-OPT-LOCK", "600.00", "TX-OPT-2");

        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Future<?> f1 = executor.submit(() -> {
            startGate.await(5, TimeUnit.SECONDS);
            executeWithRetrySimulation(event1Id);
            return null;
        });
        Future<?> f2 = executor.submit(() -> {
            startGate.await(5, TimeUnit.SECONDS);
            executeWithRetrySimulation(event2Id);
            return null;
        });

        startGate.countDown();
        f1.get(10, TimeUnit.SECONDS);
        f2.get(10, TimeUnit.SECONDS);
        executor.shutdown();

        Invoice settled = invoiceRepository.findByInvoiceCode("INV-OPT-LOCK").orElseThrow();
        assertThat(settled.getPaidAmount()).isEqualByComparingTo("1000.00");
        assertThat(settled.getOverpaidAmount()).isEqualByComparingTo("0.00");
        assertThat(settled.getStatus()).isEqualTo(InvoiceStatus.PAID);
        assertThat(paymentTransactionRepository.findByInvoiceIdOrderByCreatedAtDesc(settled.getId())).hasSize(2);
    }

    /**
     * Case 9: Giả lập Redis bị FLUSHALL (mất sạch key) rồi gửi lại event_id cũ -> Lớp 2 MySQL UNIQUE vẫn chặn.
     */
    @Test
    void redisFlushFallback_mysqlUniqueConstraintStillBlocksDuplicate() throws Exception {
        createSampleInvoice("INV-REDIS-MISS", "500.00");

        String secret = webhookProperties.getSecretKeyForProvider("PAYOS");
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String body = "{\"invoiceCode\":\"INV-REDIS-MISS\",\"amount\":500.00,\"transactionRef\":\"TX-RM\"}";
        String sig = HmacSignatureUtil.computeSignatureHex(ts, body, secret);

        // Lần 1: thành công
        mockMvc.perform(post("/api/v1/webhooks/payos")
                        .header("X-Event-Id", "evt-redis-miss")
                        .header("X-Timestamp", ts)
                        .header("X-Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.ackStatus", is("ACCEPTED")))
                .andExpect(jsonPath("$.data.duplicate", is(false)));

        // Giả lập Redis FLUSHALL / mất key sau TTL
        inMemoryRedisKeys.clear();

        // Lần 2: Redis cho qua, nhưng Lớp 2 MySQL UNIQUE(provider, event_id) chặn và vẫn trả 202 DUPLICATE_IGNORED
        mockMvc.perform(post("/api/v1/webhooks/payos")
                        .header("X-Event-Id", "evt-redis-miss")
                        .header("X-Timestamp", ts)
                        .header("X-Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.ackStatus", is("DUPLICATE_IGNORED")))
                .andExpect(jsonPath("$.data.duplicate", is(true)));

        assertThat(webhookEventRepository.count()).isEqualTo(1L);
    }

    /**
     * Case 10: Worker gặp lỗi tạm thời (OptimisticLockingFailureException) 2 lần đầu, đến lần 3 tự phục hồi thành công.
     */
    @Test
    void transientFailure_recoversOnThirdAttempt() throws Exception {
        createSampleInvoice("INV-RETRY-3", "250.00");
        Long eventId = ingestValidWebhook("evt-retry-3", "INV-RETRY-3", "250.00", "TX-R3");

        REMAINING_TRANSIENT_FAILURES.set(2);

        // Lần 1 & 2: ném lỗi để JobRunr retry, retryCount tăng lên 1 -> 2
        assertThatThrownBy(() -> webhookProcessingService.processWebhookEvent(eventId))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(webhookEventRepository.findById(eventId).orElseThrow().getRetryCount()).isEqualTo(1);

        assertThatThrownBy(() -> webhookProcessingService.processWebhookEvent(eventId))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(webhookEventRepository.findById(eventId).orElseThrow().getRetryCount()).isEqualTo(2);

        // Lần 3: thành công -> PROCESSED và hóa đơn PAID
        webhookProcessingService.processWebhookEvent(eventId);

        WebhookEvent processed = webhookEventRepository.findById(eventId).orElseThrow();
        assertThat(processed.getStatus()).isEqualTo(WebhookEventStatus.PROCESSED);
        assertThat(processed.getErrorMessage()).isNull();

        Invoice settled = invoiceRepository.findByInvoiceCode("INV-RETRY-3").orElseThrow();
        assertThat(settled.getStatus()).isEqualTo(InvoiceStatus.PAID);
        assertThat(settled.getPaidAmount()).isEqualByComparingTo("250.00");
    }

    private void createSampleInvoice(String code, String totalAmount) throws Exception {
        mockMvc.perform(post("/api/v1/invoices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {
                                  "invoiceCode": "%s",
                                  "customerName": "Resilience Tester",
                                  "totalAmount": %s
                                }
                                """, code, totalAmount)))
                .andExpect(status().isCreated());
    }

    private Long ingestValidWebhook(String eventId, String invoiceCode, String amount, String txRef) throws Exception {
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

        return webhookEventRepository.findByProviderAndEventId(PaymentProvider.SEPAY, eventId)
                .orElseThrow()
                .getId();
    }

    private void executeWithRetrySimulation(Long eventId) {
        int maxAttempts = 5;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                webhookProcessingService.processWebhookEvent(eventId);
                return;
            } catch (OptimisticLockingFailureException ex) {
                if (attempt == maxAttempts) {
                    throw ex;
                }
            }
        }
    }
}
