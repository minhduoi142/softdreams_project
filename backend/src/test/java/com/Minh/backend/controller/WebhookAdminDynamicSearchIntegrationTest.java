package com.Minh.backend.controller;

import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import com.Minh.backend.repository.PaymentTransactionRepository;
import com.Minh.backend.repository.WebhookEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Timestamp;
import java.time.Instant;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser(username = "admin", roles = "ADMIN")
class WebhookAdminDynamicSearchIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WebhookEventRepository webhookEventRepository;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() throws Exception {
        paymentTransactionRepository.deleteAll();
        webhookEventRepository.deleteAll();

        saveEvent(PaymentProvider.SEPAY, "evt-b-01", WebhookEventStatus.PROCESSED, "2026-12-15T08:00:00Z");
        saveEvent(PaymentProvider.SEPAY, "evt-a-02", WebhookEventStatus.DEAD_LETTER, "2026-12-16T10:00:00Z");
        saveEvent(PaymentProvider.PAYOS, "evt-c-03", WebhookEventStatus.DEAD_LETTER, "2026-12-16T12:00:00Z");
        saveEvent(PaymentProvider.PAYOS, "evt-d-04", WebhookEventStatus.PENDING, "2026-12-17T09:00:00Z");
    }

    @Test
    void getWebhooks_withoutFilters_returnsAllSortedByCreatedAtDesc() throws Exception {
        mockMvc.perform(get("/api/v1/admin/webhooks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements", is(4)))
                .andExpect(jsonPath("$.data.content", hasSize(4)))
                .andExpect(jsonPath("$.data.content[0].eventId", is("evt-d-04")))
                .andExpect(jsonPath("$.data.content[3].eventId", is("evt-b-01")));
    }

    @Test
    void getWebhooks_filterByStatus_returnsOnlyMatchingStatus() throws Exception {
        mockMvc.perform(get("/api/v1/admin/webhooks")
                        .param("status", "DEAD_LETTER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements", is(2)))
                .andExpect(jsonPath("$.data.content[0].eventId", is("evt-c-03")))
                .andExpect(jsonPath("$.data.content[1].eventId", is("evt-a-02")));
    }

    @Test
    void getWebhooks_filterByProviderAndExactEventId_returnsExactMatch() throws Exception {
        mockMvc.perform(get("/api/v1/admin/webhooks")
                        .param("provider", "SEPAY")
                        .param("eventId", "evt-a-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements", is(1)))
                .andExpect(jsonPath("$.data.content[0].provider", is("SEPAY")))
                .andExpect(jsonPath("$.data.content[0].eventId", is("evt-a-02")));
    }

    @Test
    void getWebhooks_filterByDateRangeAndRejectInvalidRange() throws Exception {
        mockMvc.perform(get("/api/v1/admin/webhooks")
                        .param("fromDate", "2026-12-16T00:00:00Z")
                        .param("toDate", "2026-12-16T23:59:59Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements", is(2)))
                .andExpect(jsonPath("$.data.content[0].eventId", is("evt-c-03")))
                .andExpect(jsonPath("$.data.content[1].eventId", is("evt-a-02")));

        mockMvc.perform(get("/api/v1/admin/webhooks")
                        .param("fromDate", "2026-12-17T00:00:00Z")
                        .param("toDate", "2026-12-16T00:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)));
    }

    @Test
    void getWebhooks_supportsPaginationAndWhitelistedDynamicSort() throws Exception {
        mockMvc.perform(get("/api/v1/admin/webhooks")
                        .param("page", "1")
                        .param("size", "2")
                        .param("sortBy", "eventId")
                        .param("sortDir", "asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements", is(4)))
                .andExpect(jsonPath("$.data.totalPages", is(2)))
                .andExpect(jsonPath("$.data.page", is(1)))
                .andExpect(jsonPath("$.data.content", hasSize(2)))
                .andExpect(jsonPath("$.data.content[0].eventId", is("evt-c-03")))
                .andExpect(jsonPath("$.data.content[1].eventId", is("evt-d-04")));
    }

    private void saveEvent(PaymentProvider provider, String eventId, WebhookEventStatus status, String createdAtIso)
            throws Exception {
        WebhookEvent event = WebhookEvent.builder()
                .provider(provider)
                .eventId(eventId)
                .rawPayload(objectMapper.readTree("{\"invoiceCode\":\"INV-1\",\"amount\":10000}"))
                .signature("sig")
                .eventTimestamp(1797404270L)
                .status(status)
                .retryCount(0)
                .build();
        WebhookEvent saved = webhookEventRepository.saveAndFlush(event);
        jdbcTemplate.update(
                "UPDATE webhook_events SET created_at = ? WHERE id = ?",
                Timestamp.from(Instant.parse(createdAtIso)),
                saved.getId()
        );
    }
}
