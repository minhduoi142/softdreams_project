package com.Minh.backend.entity;

import com.Minh.backend.entity.enums.PaymentProvider;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Bảng lưu toàn bộ webhook gốc nhận từ đối tác (kế thừa id, createdAt, updatedAt từ BaseEntity).
 * Ràng buộc UNIQUE(provider, event_id) là Idempotency Lớp 2 chống trùng lặp ở mức Database.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(
        name = "webhook_events",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_webhook_provider_event", columnNames = {"provider", "event_id"})
        }
)
public class WebhookEvent extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 32)
    private PaymentProvider provider;

    @Column(name = "event_id", nullable = false, length = 128)
    private String eventId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_payload", nullable = false, updatable = false, columnDefinition = "json")
    private JsonNode rawPayload;

    @Column(name = "signature", nullable = false, length = 256)
    private String signature;

    @Column(name = "event_timestamp", nullable = false)
    private Long eventTimestamp;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private WebhookEventStatus status = WebhookEventStatus.PENDING;

    @Builder.Default
    @Column(name = "retry_count", nullable = false)
    private int retryCount = 0;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "job_id", length = 64)
    private String jobId;

    @Column(name = "processed_at")
    private Instant processedAt;
}
