package com.Minh.backend.service;

import com.Minh.backend.dto.response.WebhookAckResponse;

public interface WebhookIngestionService {

    WebhookAckResponse ingest(
            String provider,
            String eventId,
            String timestampHeader,
            String signatureHeader,
            String rawBody
    );
}
