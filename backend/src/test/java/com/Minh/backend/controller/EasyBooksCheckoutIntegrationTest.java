package com.Minh.backend.controller;

import com.Minh.backend.dto.request.CheckoutPayRequest;
import com.Minh.backend.dto.request.CreatePackageOrderRequest;
import com.Minh.backend.dto.request.RegisterRequest;
import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.repository.InvoiceRepository;
import com.Minh.backend.repository.PaymentTransactionRepository;
import com.Minh.backend.repository.RefreshTokenRepository;
import com.Minh.backend.repository.WebhookEventRepository;
import com.Minh.backend.service.WebhookIdempotencyService;
import com.Minh.backend.service.WebhookProcessingService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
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
class EasyBooksCheckoutIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    @Autowired
    private WebhookEventRepository webhookEventRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private WebhookProcessingService webhookProcessingService;

    @MockitoBean
    private WebhookIdempotencyService webhookIdempotencyService;

    @BeforeEach
    void setUp() {
        paymentTransactionRepository.deleteAll();
        webhookEventRepository.deleteAll();
        invoiceRepository.deleteAll();
        refreshTokenRepository.deleteAll();

        when(webhookIdempotencyService.acquireLock(any(PaymentProvider.class), anyString())).thenReturn(true);
    }

    @Test
    void register_createEasyBooksOrder_mockPaySettlesInvoice_andEnforcesRbacAndIdor() throws Exception {
        // 1. Đăng ký tài khoản User A -> 201 Created với ROLE_USER
        String suffix = String.valueOf(System.nanoTime());
        String userA = "eb_user_a_" + suffix;
        RegisterRequest regA = new RegisterRequest();
        regA.setUsername(userA);
        regA.setPassword("Pass@123");
        regA.setFullName("Cong ty Co phan A");

        MvcResult regAResult = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regA)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.role", is("ROLE_USER")))
                .andExpect(jsonPath("$.data.accessToken", notNullValue()))
                .andReturn();

        String tokenA = objectMapper.readTree(regAResult.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        // 2. User A bị chặn 403 khi gọi endpoint Admin hoặc Simulator hoặc tạo invoice mẫu Admin
        mockMvc.perform(get("/api/v1/admin/webhooks")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status", is(403)));

        mockMvc.perform(post("/api/v1/invoices")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"invoiceCode\":\"INV-BAD\",\"customerName\":\"A\",\"totalAmount\":1000}"))
                .andExpect(status().isForbidden());

        // 3. Lấy danh mục gói EasyBooks (4 gói)
        mockMvc.perform(get("/api/v1/packages")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(4)));

        // 4. User A đặt mua gói EASYBOOKS_STARTER (1,500,000 VND)
        CreatePackageOrderRequest orderReq = new CreatePackageOrderRequest();
        orderReq.setPackageCode("EASYBOOKS_STARTER");
        orderReq.setCustomerName("Cong ty Co phan A");

        MvcResult orderResult = mockMvc.perform(post("/api/v1/checkout/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(orderReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.servicePackageCode", is("EASYBOOKS_STARTER")))
                .andExpect(jsonPath("$.data.totalAmount", is(1500000.0)))
                .andExpect(jsonPath("$.data.status", is("UNPAID")))
                .andReturn();

        JsonNode orderData = objectMapper.readTree(orderResult.getResponse().getContentAsString()).path("data");
        long orderId = orderData.path("id").asLong();

        // 5. User A kích hoạt thanh toán qua Mock Gateway (SEPAY) -> 202 ACCEPTED
        CheckoutPayRequest payReq = new CheckoutPayRequest();
        payReq.setProvider(PaymentProvider.SEPAY);

        MvcResult payResult = mockMvc.perform(post("/api/v1/checkout/orders/" + orderId + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payReq)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.ackStatus", is("ACCEPTED")))
                .andExpect(jsonPath("$.data.amount", is(1500000.0)))
                .andReturn();

        String eventId = objectMapper.readTree(payResult.getResponse().getContentAsString())
                .path("data").path("eventId").asText();
        WebhookEvent queuedEvent = webhookEventRepository.findByProviderAndEventId(PaymentProvider.SEPAY, eventId)
                .orElseThrow();
        webhookProcessingService.processWebhookEvent(queuedEvent.getId());

        mockMvc.perform(get("/api/v1/invoices")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].status", is("PAID")))
                .andExpect(jsonPath("$.data.content[0].paidAmount", is(1500000.0)));

        mockMvc.perform(get("/api/v1/invoices/" + orderId + "/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)));

        // 6. Đăng ký User B -> kiểm tra IDOR: User B không thấy đơn của A, và nhận 403 nếu cố hủy/xem/pay đơn A
        String userB = "eb_user_b_" + suffix;
        RegisterRequest regB = new RegisterRequest();
        regB.setUsername(userB);
        regB.setPassword("Pass@123");
        regB.setFullName("Cong ty B");

        MvcResult regBResult = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regB)))
                .andExpect(status().isCreated())
                .andReturn();
        String tokenB = objectMapper.readTree(regBResult.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        mockMvc.perform(get("/api/v1/invoices")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements", is(0)));

        mockMvc.perform(get("/api/v1/invoices/" + orderId + "/transactions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/v1/invoices/" + orderId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/checkout/orders/" + orderId + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payReq)))
                .andExpect(status().isForbidden());
    }
}
