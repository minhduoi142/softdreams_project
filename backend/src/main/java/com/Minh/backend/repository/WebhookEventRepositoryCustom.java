package com.Minh.backend.repository;

import com.Minh.backend.dto.request.WebhookFilterRequest;
import com.Minh.backend.entity.WebhookEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Custom repository interface cho truy vấn tìm kiếm động trên bảng webhook_events.
 */
public interface WebhookEventRepositoryCustom {

    Page<WebhookEvent> searchDynamic(WebhookFilterRequest filter, Pageable pageable);
}
