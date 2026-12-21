package com.Minh.backend.controller;

import com.Minh.backend.dto.request.PageRequestDTO;
import com.Minh.backend.dto.request.WebhookFilterRequest;
import com.Minh.backend.dto.response.ApiResponse;
import com.Minh.backend.dto.response.PageResponse;
import com.Minh.backend.dto.response.WebhookEventResponse;
import com.Minh.backend.service.WebhookAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API quản trị cho Dashboard: tra cứu Audit Log các webhook_events và kích hoạt Replay cho các event lỗi DEAD_LETTER.
 */
@RestController
@RequestMapping("/api/v1/admin/webhooks")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Webhook Admin", description = "Audit webhook events and replay DEAD_LETTER events")
public class WebhookAdminController {

    private final WebhookAdminService webhookAdminService;

    @GetMapping
    @Operation(
            summary = "List webhook events with dynamic filters and pagination",
            description = "Supports optional filtering by status, provider, exact eventId, and createdAt range (fromDate, toDate)."
    )
    public ResponseEntity<ApiResponse<PageResponse<WebhookEventResponse>>> getWebhooks(
            @Valid @ModelAttribute WebhookFilterRequest filter,
            @Valid @ModelAttribute PageRequestDTO pageRequest
    ) {
        PageResponse<WebhookEventResponse> page = webhookAdminService.getWebhooks(filter, pageRequest);
        return ResponseEntity.ok(ApiResponse.ok(page, "Webhook events retrieved successfully"));
    }

    @PostMapping("/{id}/replay")
    @Operation(summary = "Replay a DEAD_LETTER webhook event")
    public ResponseEntity<ApiResponse<WebhookEventResponse>> replayWebhook(@PathVariable("id") Long id) {
        WebhookEventResponse replayed = webhookAdminService.replayWebhook(id);
        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(ApiResponse.<WebhookEventResponse>builder()
                        .status(HttpStatus.ACCEPTED.value())
                        .message("Webhook event queued for replay")
                        .data(replayed)
                        .errors(null)
                        .build());
    }
}
