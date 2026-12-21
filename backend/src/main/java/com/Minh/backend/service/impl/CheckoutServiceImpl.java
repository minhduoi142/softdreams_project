package com.Minh.backend.service.impl;

import com.Minh.backend.config.WebhookProperties;
import com.Minh.backend.dto.request.CheckoutPayRequest;
import com.Minh.backend.dto.request.CreatePackageOrderRequest;
import com.Minh.backend.dto.request.WebhookPayloadRequest;
import com.Minh.backend.dto.response.CheckoutPayResponse;
import com.Minh.backend.dto.response.EasyBooksPackageResponse;
import com.Minh.backend.dto.response.InvoiceResponse;
import com.Minh.backend.dto.response.WebhookAckResponse;
import com.Minh.backend.entity.Invoice;
import com.Minh.backend.entity.User;
import com.Minh.backend.entity.enums.EasyBooksPackage;
import com.Minh.backend.entity.enums.InvoiceStatus;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.exception.ResourceNotFoundException;
import com.Minh.backend.mapper.InvoiceMapper;
import com.Minh.backend.repository.InvoiceRepository;
import com.Minh.backend.repository.UserRepository;
import com.Minh.backend.service.CheckoutService;
import com.Minh.backend.service.WebhookIngestionService;
import com.Minh.backend.util.HmacSignatureUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Service phục vụ Cổng khách hàng EasyBooks:
 * - Cung cấp danh mục gói phần mềm kế toán EasyBooks.
 * - Tạo hóa đơn đăng ký gói gắn với tài khoản sở hữu (user_id).
 * - Đóng vai trò Mock Payment Gateway: ký HMAC-SHA256 và bắn sự kiện vào WebhookIngestionService.ingest(...).
 */
@Service
@RequiredArgsConstructor
public class CheckoutServiceImpl implements CheckoutService {

    private final InvoiceRepository invoiceRepository;
    private final UserRepository userRepository;
    private final InvoiceMapper invoiceMapper;
    private final WebhookIngestionService webhookIngestionService;
    private final WebhookProperties webhookProperties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Override
    public List<EasyBooksPackageResponse> getPackages() {
        return Arrays.stream(EasyBooksPackage.values())
                .map(pkg -> EasyBooksPackageResponse.builder()
                        .code(pkg.getCode())
                        .name(pkg.getDisplayName())
                        .billingCycle(pkg.getBillingCycle())
                        .price(pkg.getPrice())
                        .description(pkg.getDescription())
                        .build())
                .toList();
    }

    @Override
    @Transactional
    public InvoiceResponse createPackageOrder(String username, CreatePackageOrderRequest request) {
        User owner = userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User", "username", username));
        EasyBooksPackage selectedPackage = EasyBooksPackage.fromCode(request.getPackageCode());

        String resolvedCustomerName = (request.getCustomerName() != null && !request.getCustomerName().isBlank())
                ? request.getCustomerName().trim()
                : owner.getFullName();

        String invoiceCode = generateUniqueInvoiceCode();

        Invoice invoice = Invoice.builder()
                .invoiceCode(invoiceCode)
                .customerName(resolvedCustomerName)
                .user(owner)
                .servicePackageCode(selectedPackage.getCode())
                .servicePackageName(selectedPackage.getDisplayName())
                .totalAmount(selectedPackage.getPrice().setScale(2, RoundingMode.HALF_UP))
                .paidAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .overpaidAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .status(InvoiceStatus.UNPAID)
                .build();

        Invoice saved = invoiceRepository.save(invoice);
        return invoiceMapper.toResponse(saved);
    }

    @Override
    public CheckoutPayResponse payOrder(String username, boolean isAdmin, Long invoiceId, CheckoutPayRequest request) {
        Invoice invoice = invoiceRepository.findByIdWithUser(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", "id", invoiceId));

        assertOwnerOrAdmin(invoice, username, isAdmin);

        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new BusinessException("Cannot pay a cancelled invoice", HttpStatus.BAD_REQUEST);
        }
        if (invoice.getStatus() == InvoiceStatus.PAID) {
            throw new BusinessException(
                    "Invoice is already settled with status: " + invoice.getStatus(),
                    HttpStatus.BAD_REQUEST
            );
        }

        BigDecimal remaining = invoice.getTotalAmount().subtract(invoice.getPaidAmount());
        BigDecimal paymentAmount = (request.getAmount() != null)
                ? request.getAmount().setScale(2, RoundingMode.HALF_UP)
                : remaining.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        if (paymentAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Payment amount must be greater than 0", HttpStatus.BAD_REQUEST);
        }

        String secretKey = webhookProperties.getSecretKeyForProvider(request.getProvider().name());
        if (secretKey == null || secretKey.isBlank()) {
            throw new BusinessException(
                    "Webhook secret key is not configured for provider: " + request.getProvider(),
                    HttpStatus.BAD_REQUEST
            );
        }

        String shortToken = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        String eventId = "evt_eb_" + shortToken.toLowerCase();
        String transactionRef = "EB-TX-" + shortToken;
        String timestampHeader = String.valueOf(Instant.now(clock).getEpochSecond());

        WebhookPayloadRequest webhookPayload = WebhookPayloadRequest.builder()
                .invoiceCode(invoice.getInvoiceCode())
                .amount(paymentAmount)
                .transactionRef(transactionRef)
                .build();
        String rawBody = serializePayload(webhookPayload);
        String signature = HmacSignatureUtil.computeSignatureHex(timestampHeader, rawBody, secretKey);

        WebhookAckResponse ack = webhookIngestionService.ingest(
                request.getProvider().name(),
                eventId,
                timestampHeader,
                signature,
                rawBody
        );

        return CheckoutPayResponse.builder()
                .invoiceCode(invoice.getInvoiceCode())
                .provider(request.getProvider())
                .eventId(eventId)
                .amount(paymentAmount)
                .transactionRef(transactionRef)
                .ackStatus(ack.getAckStatus())
                .message("Mock payment webhook signed & dispatched for asynchronous settlement")
                .build();
    }

    private String generateUniqueInvoiceCode() {
        for (int attempt = 0; attempt < 5; attempt++) {
            String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
            String candidate = "EB-" + suffix;
            if (!invoiceRepository.existsByInvoiceCode(candidate)) {
                return candidate;
            }
        }
        return "EB-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    private void assertOwnerOrAdmin(Invoice invoice, String username, boolean isAdmin) {
        if (isAdmin) {
            return;
        }
        User owner = invoice.getUser();
        if (owner == null || !owner.getUsername().equals(username)) {
            throw new BusinessException("Forbidden: you do not own this invoice", HttpStatus.FORBIDDEN);
        }
    }

    private String serializePayload(WebhookPayloadRequest payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new BusinessException("Unable to serialize mock payment webhook payload", HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }
}
