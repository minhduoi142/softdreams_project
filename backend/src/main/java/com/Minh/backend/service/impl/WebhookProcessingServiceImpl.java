package com.Minh.backend.service.impl;

import com.Minh.backend.dto.request.WebhookPayloadRequest;
import com.Minh.backend.entity.Invoice;
import com.Minh.backend.entity.PaymentTransaction;
import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.InvoiceStatus;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import com.Minh.backend.exception.NonRetryableWebhookException;
import com.Minh.backend.repository.InvoiceRepository;
import com.Minh.backend.repository.PaymentTransactionRepository;
import com.Minh.backend.repository.WebhookEventRepository;
import com.Minh.backend.service.WebhookProcessingService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jobrunr.jobs.annotations.Job;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;

/**
 * JobRunr Background Worker xử lý gạch nợ hóa đơn bất đồng bộ.
 * Tách transaction thành 3 pha độc lập để kiểm soát chính xác retry vs DEAD_LETTER:
 * - TX1: Đánh dấu webhook_event -> PROCESSING.
 * - TX2: Thực thi gạch nợ BigDecimal + ghi payment_transactions (rollback sạch nếu lỗi).
 * - TX3 (nếu TX2 fail): Phân loại NonRetryable -> DEAD_LETTER (không retry); lỗi tạm thời -> tăng retryCount & rethrow để JobRunr retry.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookProcessingServiceImpl implements WebhookProcessingService {

    private static final int MAX_JOBRUNR_RETRIES = 5;

    private final WebhookEventRepository webhookEventRepository;
    private final InvoiceRepository invoiceRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * Entry point được JobRunr worker gọi (tối đa 5 lần retry theo Exponential Backoff).
     */
    @Override
    @Job(name = "Process webhook event %0", retries = MAX_JOBRUNR_RETRIES)
    public void processWebhookEvent(Long webhookEventId) {
        // TX1: Chuyển trạng thái sang PROCESSING; bỏ qua nếu event không tồn tại hoặc đã PROCESSED
        WebhookEvent initialEvent = transactionTemplate.execute(status -> {
            WebhookEvent event = webhookEventRepository.findById(webhookEventId).orElse(null);
            if (event == null || event.getStatus() == WebhookEventStatus.PROCESSED) {
                return null;
            }
            event.setStatus(WebhookEventStatus.PROCESSING);
            return webhookEventRepository.save(event);
        });

        if (initialEvent == null) {
            return;
        }

        try {
            // TX2: Gạch nợ nguyên tử (cập nhật Invoice + tạo PaymentTransaction + đánh dấu PROCESSED)
            transactionTemplate.executeWithoutResult(status -> settleEventTransactionally(webhookEventId));
        } catch (NonRetryableWebhookException ex) {
            // Lỗi nghiệp vụ không thể tự sửa (thiếu hóa đơn, hóa đơn CANCELLED, sai payload) -> DEAD_LETTER và return (không retry)
            log.warn("Non-retryable webhook error for event {}: {}", webhookEventId, ex.getMessage());
            markDeadLetter(webhookEventId, ex.getMessage());
        } catch (RuntimeException ex) {
            // Lỗi tạm thời (vd: OptimisticLockingFailureException @Version, rớt DB) -> ghi nhận retryCount và ném ra cho JobRunr retry
            int updatedRetryCount = recordTransientFailure(webhookEventId, ex.getMessage());
            if (updatedRetryCount > MAX_JOBRUNR_RETRIES) {
                log.error("Max retries exceeded for webhook event {}. Moved to DEAD_LETTER.", webhookEventId, ex);
                markDeadLetter(webhookEventId, "Max retries exceeded: " + ex.getMessage());
            } else {
                log.warn("Transient failure (attempt {}) for webhook event {}. Triggering JobRunr retry.",
                        updatedRetryCount, webhookEventId, ex);
            }
            throw ex;
        }
    }

    /**
     * Gạch nợ hóa đơn trong 1 DB transaction duy nhất:
     * kiểm tra trùng ở bảng payment_transactions -> cộng tiền BigDecimal -> saveAndFlush (@Version) -> ghi ledger -> PROCESSED.
     */
    private void settleEventTransactionally(Long webhookEventId) {
        WebhookEvent event = webhookEventRepository.findById(webhookEventId)
                .orElseThrow(() -> new NonRetryableWebhookException("WebhookEvent not found: " + webhookEventId));

        if (event.getStatus() == WebhookEventStatus.PROCESSED) {
            return;
        }

        // Chốt chặn Idempotency tầng Worker: nếu webhook này đã tạo PaymentTransaction trước đó thì không cộng tiền lại
        if (paymentTransactionRepository.existsByWebhookEventId(webhookEventId)) {
            event.setStatus(WebhookEventStatus.PROCESSED);
            event.setErrorMessage(null);
            event.setProcessedAt(Instant.now(clock));
            webhookEventRepository.save(event);
            return;
        }

        WebhookPayloadRequest payload = parsePayload(event.getRawPayload());
        validatePayload(payload);

        Invoice invoice = invoiceRepository.findByInvoiceCode(payload.getInvoiceCode().trim())
                .orElseThrow(() -> new NonRetryableWebhookException(
                        "Invoice not found with code: " + payload.getInvoiceCode()
                ));

        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw new NonRetryableWebhookException("Cannot settle cancelled invoice: " + invoice.getInvoiceCode());
        }

        // Tính toán tiền tệ chính xác bằng BigDecimal (2 chữ số thập phân) cho 3 trạng thái: PARTIAL / PAID / Trả thừa
        BigDecimal txAmount = payload.getAmount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalAmount = invoice.getTotalAmount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal currentPaid = invoice.getPaidAmount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal newPaidAmount = currentPaid.add(txAmount).setScale(2, RoundingMode.HALF_UP);

        int comparison = newPaidAmount.compareTo(totalAmount);
        if (comparison < 0) {
            invoice.setStatus(InvoiceStatus.PARTIAL);
            invoice.setOverpaidAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        } else if (comparison == 0) {
            invoice.setStatus(InvoiceStatus.PAID);
            invoice.setOverpaidAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        } else {
            invoice.setStatus(InvoiceStatus.PAID);
            invoice.setOverpaidAmount(newPaidAmount.subtract(totalAmount).setScale(2, RoundingMode.HALF_UP));
        }
        invoice.setPaidAmount(newPaidAmount);

        // Flush ngay để JPA @Version phát hiện xung đột ghi đồng thời ngay trong transaction này
        Invoice savedInvoice = invoiceRepository.saveAndFlush(invoice);

        // Ghi sổ cái từng lần thanh toán (ràng buộc UNIQUE webhook_event_id)
        PaymentTransaction transaction = PaymentTransaction.builder()
                .invoice(savedInvoice)
                .webhookEvent(event)
                .provider(event.getProvider())
                .externalTxRef(payload.getTransactionRef())
                .amount(txAmount)
                .balanceAfter(newPaidAmount)
                .build();
        paymentTransactionRepository.save(transaction);

        event.setStatus(WebhookEventStatus.PROCESSED);
        event.setErrorMessage(null);
        event.setProcessedAt(Instant.now(clock));
        webhookEventRepository.save(event);
    }

    private WebhookPayloadRequest parsePayload(JsonNode rawPayload) {
        if (rawPayload == null || !rawPayload.isObject()) {
            throw new NonRetryableWebhookException("Malformed webhook JSON payload");
        }
        try {
            return objectMapper.treeToValue(rawPayload, WebhookPayloadRequest.class);
        } catch (JsonProcessingException ex) {
            throw new NonRetryableWebhookException("Malformed webhook JSON payload", ex);
        }
    }

    private void validatePayload(WebhookPayloadRequest payload) {
        if (payload == null) {
            throw new NonRetryableWebhookException("Webhook payload cannot be null");
        }
        if (payload.getInvoiceCode() == null || payload.getInvoiceCode().isBlank()) {
            throw new NonRetryableWebhookException("Missing invoiceCode in webhook payload");
        }
        if (payload.getAmount() == null || payload.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new NonRetryableWebhookException("Payment amount must be greater than 0");
        }
    }

    private void markDeadLetter(Long webhookEventId, String errorMessage) {
        transactionTemplate.executeWithoutResult(status ->
                webhookEventRepository.findById(webhookEventId).ifPresent(event -> {
                    event.setStatus(WebhookEventStatus.DEAD_LETTER);
                    event.setErrorMessage(errorMessage);
                    event.setProcessedAt(Instant.now(clock));
                    webhookEventRepository.save(event);
                })
        );
    }

    private int recordTransientFailure(Long webhookEventId, String errorMessage) {
        Integer count = transactionTemplate.execute(status ->
                webhookEventRepository.findById(webhookEventId).map(event -> {
                    int nextCount = event.getRetryCount() + 1;
                    event.setRetryCount(nextCount);
                    event.setErrorMessage(errorMessage);
                    webhookEventRepository.save(event);
                    return nextCount;
                }).orElse(0)
        );
        return count != null ? count : 0;
    }
}
