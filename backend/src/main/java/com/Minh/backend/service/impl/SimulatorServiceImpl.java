package com.Minh.backend.service.impl;

import com.Minh.backend.config.WebhookProperties;
import com.Minh.backend.dto.request.SimulatorSendRequest;
import com.Minh.backend.dto.request.WebhookPayloadRequest;
import com.Minh.backend.dto.response.SimulatorAttemptResult;
import com.Minh.backend.dto.response.SimulatorSendResponse;
import com.Minh.backend.dto.response.WebhookAckResponse;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.exception.WebhookAuthenticationException;
import com.Minh.backend.service.SimulatorService;
import com.Minh.backend.service.WebhookIngestionService;
import com.Minh.backend.util.HmacSignatureUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Service giả lập đối tác thanh toán (chỉ dùng cho môi trường dev/test):
 * Tự lấy secretKey ở Backend để ký HMAC-SHA256 và gọi lại đúng luồng WebhookIngestionService.ingest(...)
 * nhằm kiểm thử các kịch bản: thanh toán hợp lệ, gửi trùng, sai chữ ký (401), timestamp quá hạn (401).
 */
@Service
@RequiredArgsConstructor
public class SimulatorServiceImpl implements SimulatorService {

    private final WebhookIngestionService webhookIngestionService;
    private final WebhookProperties webhookProperties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /**
     * Ký payload và thực thi gửi liên tiếp {@code sendCount} lần với cùng {@code eventId} để quan sát Idempotency.
     */
    @Override
    public SimulatorSendResponse signAndSend(SimulatorSendRequest request) {
        // Bước 1: Serialize JSON rawBody cố định để chữ ký khớp từng byte
        String rawBody = serializePayload(request);
        Instant now = Instant.now(clock);
        // Bước 2: Nếu bật expiredTimestamp -> lùi thời gian vượt quá ngưỡng 300s để test Anti-Replay
        long timestampEpoch = request.isExpiredTimestamp()
                ? now.minusSeconds(webhookProperties.getTimestampToleranceSeconds() + 300L).getEpochSecond()
                : now.getEpochSecond();
        String timestampHeader = String.valueOf(timestampEpoch);

        String secretKey = webhookProperties.getSecretKeyForProvider(request.getProvider().name());
        if (secretKey == null || secretKey.isBlank()) {
            throw new BusinessException(
                    "Webhook secret key is not configured for provider: " + request.getProvider(),
                    HttpStatus.BAD_REQUEST
            );
        }

        // Bước 3: Tính chữ ký chuẩn hoặc cố tình làm sai 8 ký tự đầu nếu bật invalidSignature
        String validSignature = HmacSignatureUtil.computeSignatureHex(timestampHeader, rawBody, secretKey);
        String signatureToSend = request.isInvalidSignature()
                ? "deadbeef" + validSignature.substring(8)
                : validSignature;

        // Bước 4: Gọi vào luồng ingest N lần và gom kết quả từng lần (202 ACCEPTED / 202 DUPLICATE_IGNORED / 401 / 400)
        List<SimulatorAttemptResult> attempts = new ArrayList<>();
        for (int i = 1; i <= request.getSendCount(); i++) {
            attempts.add(executeAttempt(i, request, timestampHeader, signatureToSend, rawBody));
        }

        return SimulatorSendResponse.builder()
                .provider(request.getProvider())
                .eventId(request.getEventId().trim())
                .generatedTimestamp(timestampHeader)
                .generatedSignature(signatureToSend)
                .attempts(attempts)
                .build();
    }

    private SimulatorAttemptResult executeAttempt(
            int attemptNumber,
            SimulatorSendRequest request,
            String timestampHeader,
            String signature,
            String rawBody
    ) {
        try {
            WebhookAckResponse ack = webhookIngestionService.ingest(
                    request.getProvider().name(),
                    request.getEventId(),
                    timestampHeader,
                    signature,
                    rawBody
            );
            String msg = ack.isDuplicate()
                    ? "Duplicate webhook ignored"
                    : "Webhook accepted for asynchronous processing";
            return SimulatorAttemptResult.builder()
                    .attemptNumber(attemptNumber)
                    .httpStatus(HttpStatus.ACCEPTED.value())
                    .message(msg)
                    .ackStatus(ack.getAckStatus())
                    .duplicate(ack.isDuplicate())
                    .build();
        } catch (WebhookAuthenticationException ex) {
            return SimulatorAttemptResult.builder()
                    .attemptNumber(attemptNumber)
                    .httpStatus(HttpStatus.UNAUTHORIZED.value())
                    .message(ex.getMessage())
                    .ackStatus(null)
                    .duplicate(false)
                    .build();
        } catch (BusinessException ex) {
            return SimulatorAttemptResult.builder()
                    .attemptNumber(attemptNumber)
                    .httpStatus(ex.getStatus().value())
                    .message(ex.getMessage())
                    .ackStatus(null)
                    .duplicate(false)
                    .build();
        }
    }

    private String serializePayload(SimulatorSendRequest request) {
        WebhookPayloadRequest payload = WebhookPayloadRequest.builder()
                .invoiceCode(request.getInvoiceCode().trim())
                .amount(request.getAmount())
                .transactionRef(request.getTransactionRef())
                .build();
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize simulator payload", ex);
        }
    }
}
