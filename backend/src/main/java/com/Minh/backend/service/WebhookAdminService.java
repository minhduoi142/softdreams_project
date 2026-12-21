package com.Minh.backend.service;

import com.Minh.backend.dto.request.PageRequestDTO;
import com.Minh.backend.dto.request.WebhookFilterRequest;
import com.Minh.backend.dto.response.DashboardSummaryResponse;
import com.Minh.backend.dto.response.PageResponse;
import com.Minh.backend.dto.response.WebhookEventResponse;

public interface WebhookAdminService {

    PageResponse<WebhookEventResponse> getWebhooks(
            WebhookFilterRequest filter,
            PageRequestDTO pageRequest
    );

    WebhookEventResponse replayWebhook(Long id);

    DashboardSummaryResponse getDashboardSummary();
}
