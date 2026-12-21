package com.Minh.backend.mapper;

import com.Minh.backend.dto.response.WebhookEventResponse;
import com.Minh.backend.entity.WebhookEvent;
import org.springframework.stereotype.Component;

@Component
public class WebhookEventMapper {

    public WebhookEventResponse toResponse(WebhookEvent event) {
        if (event == null) {
            return null;
        }
        return WebhookEventResponse.builder()
                .id(event.getId())
                .provider(event.getProvider())
                .eventId(event.getEventId())
                .rawPayload(event.getRawPayload() != null ? event.getRawPayload().toString() : null)
                .status(event.getStatus())
                .retryCount(event.getRetryCount())
                .errorMessage(event.getErrorMessage())
                .jobId(event.getJobId())
                .processedAt(event.getProcessedAt())
                .createdAt(event.getCreatedAt())
                .updatedAt(event.getUpdatedAt())
                .build();
    }
}
