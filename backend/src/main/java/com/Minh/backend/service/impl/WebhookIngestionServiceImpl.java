package com.Minh.backend.service.impl;

import com.Minh.backend.dto.response.WebhookAckResponse;
import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookAckStatus;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.repository.WebhookEventRepository;
import com.Minh.backend.service.WebhookIdempotencyService;
import com.Minh.backend.service.WebhookIngestionService;
import com.Minh.backend.service.WebhookProcessingService;
import com.Minh.backend.service.WebhookSecurityService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.jobrunr.jobs.JobId;
import org.jobrunr.scheduling.JobScheduler;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

/**
 * Điều phối toàn bộ giai đoạn tiếp nhận Webhook (Ingestion Pipeline):
 * 1) Xác thực chữ ký & timestamp -> 2) Kiểm tra JSON hợp lệ -> 3) Idempotency Lớp 1 (Redis SETNX)
 * -> 4) Idempotency Lớp 2 (MySQL UNIQUE) & lưu trạng thái PENDING -> 5) Đẩy job sang JobRunr xử lý bất đồng bộ.
 */
@Service
@RequiredArgsConstructor
public class WebhookIngestionServiceImpl implements WebhookIngestionService {

    private final WebhookSecurityService webhookSecurityService;
    private final WebhookIdempotencyService webhookIdempotencyService;
    private final WebhookProcessingService webhookProcessingService;
    private final WebhookEventRepository webhookEventRepository;
    private final JobScheduler jobScheduler;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    @Override
    public WebhookAckResponse ingest(
            String providerParam,
            String eventId,
            String timestampHeader,
            String signatureHeader,
            String rawBody
    ) {
        // Bước 1: Xác thực provider, header X-Event-Id, cửa sổ thời gian và HMAC-SHA256
        PaymentProvider provider = webhookSecurityService.validateAndAuthenticate(
                providerParam,
                eventId,
                timestampHeader,
                signatureHeader,
                rawBody
        );

        String normalizedEventId = eventId.trim();
        long parsedTimestamp = webhookSecurityService.parseTimestampOrThrow(timestampHeader);
        // Bước 2: Parse trước sang JsonNod e để đảm bảo rawBody là JSON hợp lệ trước khi ghi cột JSON
        JsonNode payloadJson = parseJsonPayload(rawBody);

        // Bước 3 (Lớp 1 - Redis): Chặn nhanh request trùng trong TTL 24h; trả 202 DUPLICATE_IGNORED
        boolean acquiredInRedis = webhookIdempotencyService.acquireLock(provider, normalizedEventId);
        if (!acquiredInRedis) {
            return WebhookAckResponse.builder()
                    .webhookEventId(null)
                    .provider(provider)
                    .eventId(normalizedEventId)
                    .ackStatus(WebhookAckStatus.DUPLICATE_IGNORED)
                    .duplicate(true)
                    .build();
        }

        // Bước 4 (Lớp 2 - MySQL): Lưu bản ghi PENDING; nếu race-condition hoặc hết TTL Redis -> bắt UNIQUE(provider, event_id)
        WebhookEvent savedEvent;
        try {
            WebhookEvent newEvent = WebhookEvent.builder()
                    .provider(provider)
                    .eventId(normalizedEventId)
                    .rawPayload(payloadJson)
                    .signature(signatureHeader.trim())
                    .eventTimestamp(parsedTimestamp)
                    .status(WebhookEventStatus.PENDING)
                    .retryCount(0)
                    .build();

            savedEvent = transactionTemplate.execute(status -> webhookEventRepository.saveAndFlush(newEvent));
        } catch (DataIntegrityViolationException ex) {
            // Trùng lặp bị chặn bởi MySQL UNIQUE -> trả 202 DUPLICATE_IGNORED thay vì 500/409 để đối tác ngừng retry
            Optional<WebhookEvent> existing = webhookEventRepository.findByProviderAndEventId(provider, normalizedEventId);
            if (existing.isPresent()) {
                return WebhookAckResponse.builder()
                        .webhookEventId(existing.get().getId())
                        .provider(provider)
                        .eventId(normalizedEventId)
                        .ackStatus(WebhookAckStatus.DUPLICATE_IGNORED)
                        .duplicate(true)
                        .build();
            }
            webhookIdempotencyService.releaseLock(provider, normalizedEventId);
            throw ex;
        } catch (RuntimeException ex) {
            // Lỗi kỹ thuật DB khác: xóa khóa Redis để đối tác có thể gửi lại hợp lệ
            webhookIdempotencyService.releaseLock(provider, normalizedEventId);
            throw ex;
        }

        if (savedEvent == null) {
            webhookIdempotencyService.releaseLock(provider, normalizedEventId);
            throw new IllegalStateException("Failed to persist webhook event");
        }

        // Bước 5: Đẩy job vào JobRunr chạy nền (gạch nợ hóa đơn bất đồng bộ) và lưu jobId để trace
        Long savedEventId = savedEvent.getId();
        JobId jobId = jobScheduler.enqueue(() -> webhookProcessingService.processWebhookEvent(savedEventId));
        if (jobId != null) {
            transactionTemplate.executeWithoutResult(status ->
                    webhookEventRepository.findById(savedEventId).ifPresent(event -> {
                        event.setJobId(jobId.toString());
                        webhookEventRepository.save(event);
                    })
            );
        }

        return WebhookAckResponse.builder()
                .webhookEventId(savedEventId)
                .provider(provider)
                .eventId(normalizedEventId)
                .ackStatus(WebhookAckStatus.ACCEPTED)
                .duplicate(false)
                .build();
    }

    private JsonNode parseJsonPayload(String rawBody) {
        if (rawBody == null || rawBody.isBlank()) {
            throw new BusinessException("Webhook payload must not be empty", HttpStatus.BAD_REQUEST);
        }
        try {
            return objectMapper.readTree(rawBody);
        } catch (JsonProcessingException ex) {
            throw new BusinessException("Webhook payload must be valid JSON", HttpStatus.BAD_REQUEST);
        }
    }
}
