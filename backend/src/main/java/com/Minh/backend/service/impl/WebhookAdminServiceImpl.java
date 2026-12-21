package com.Minh.backend.service.impl;

import com.Minh.backend.dto.request.PageRequestDTO;
import com.Minh.backend.dto.request.WebhookFilterRequest;
import com.Minh.backend.dto.response.DashboardSummaryResponse;
import com.Minh.backend.dto.response.PageResponse;
import com.Minh.backend.dto.response.WebhookEventResponse;
import com.Minh.backend.entity.WebhookEvent;
import com.Minh.backend.entity.enums.InvoiceStatus;
import com.Minh.backend.entity.enums.WebhookEventStatus;
import com.Minh.backend.exception.BusinessException;
import com.Minh.backend.exception.ResourceNotFoundException;
import com.Minh.backend.mapper.WebhookEventMapper;
import com.Minh.backend.repository.InvoiceRepository;
import com.Minh.backend.repository.WebhookEventRepository;
import com.Minh.backend.service.WebhookAdminService;
import com.Minh.backend.service.WebhookProcessingService;
import lombok.RequiredArgsConstructor;
import org.jobrunr.jobs.JobId;
import org.jobrunr.scheduling.JobScheduler;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Service quản trị Audit Log Webhook: truy vấn danh sách động (Custom Repository),
 * thống kê KPI tổng hợp Dashboard và kích hoạt Replay thủ công cho DEAD_LETTER.
 */
@Service
@RequiredArgsConstructor
public class WebhookAdminServiceImpl implements WebhookAdminService {

    private final WebhookEventRepository webhookEventRepository;
    private final InvoiceRepository invoiceRepository;
    private final WebhookEventMapper webhookEventMapper;
    private final WebhookProcessingService webhookProcessingService;
    private final JobScheduler jobScheduler;

    /**
     * Truy vấn danh sách webhook_events phân trang bằng truy vấn JPQL động (EntityManager).
     */
    @Override
    @Transactional(readOnly = true)
    public PageResponse<WebhookEventResponse> getWebhooks(
            WebhookFilterRequest filter,
            PageRequestDTO pageRequest
    ) {
        if (filter != null
                && filter.getFromDate() != null
                && filter.getToDate() != null
                && filter.getFromDate().isAfter(filter.getToDate())) {
            throw new BusinessException("fromDate must not be after toDate", HttpStatus.BAD_REQUEST);
        }

        Page<WebhookEvent> page = webhookEventRepository.searchDynamic(filter, pageRequest.toPageable());

        List<WebhookEventResponse> content = page.getContent().stream()
                .map(webhookEventMapper::toResponse)
                .toList();

        return PageResponse.from(page, content);
    }

    /**
     * Đưa một event DEAD_LETTER quay về trạng thái PENDING (reset retryCount = 0) và xếp hàng lại vào JobRunr.
     */
    @Override
    @Transactional
    public WebhookEventResponse replayWebhook(Long id) {
        WebhookEvent event = webhookEventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("WebhookEvent", "id", id));

        if (event.getStatus() != WebhookEventStatus.DEAD_LETTER) {
            throw new BusinessException(
                    "Only DEAD_LETTER webhook events can be replayed. Current status: " + event.getStatus(),
                    HttpStatus.BAD_REQUEST
            );
        }

        event.setStatus(WebhookEventStatus.PENDING);
        event.setRetryCount(0);
        event.setErrorMessage(null);
        event.setProcessedAt(null);

        Long eventId = event.getId();
        JobId jobId = jobScheduler.enqueue(() -> webhookProcessingService.processWebhookEvent(eventId));
        if (jobId != null) {
            event.setJobId(jobId.toString());
        }

        WebhookEvent saved = webhookEventRepository.save(event);
        return webhookEventMapper.toResponse(saved);
    }

    /**
     * Tổng hợp số liệu KPIs từ MySQL (COUNT & SUM) cho phần đầu Dashboard.
     */
    @Override
    @Transactional(readOnly = true)
    public DashboardSummaryResponse getDashboardSummary() {
        long unpaidInvoices = invoiceRepository.countByStatus(InvoiceStatus.UNPAID);
        long partialInvoices = invoiceRepository.countByStatus(InvoiceStatus.PARTIAL);
        long paidInvoices = invoiceRepository.countByStatus(InvoiceStatus.PAID);
        long cancelledInvoices = invoiceRepository.countByStatus(InvoiceStatus.CANCELLED);

        BigDecimal collected = safeScale(invoiceRepository.sumPaidAmount());
        BigDecimal overpaid = safeScale(invoiceRepository.sumOverpaidAmount());

        long processedWebhooks = webhookEventRepository.countByStatus(WebhookEventStatus.PROCESSED);
        long deadLetterWebhooks = webhookEventRepository.countByStatus(WebhookEventStatus.DEAD_LETTER);
        long pendingWebhooks = webhookEventRepository.countByStatus(WebhookEventStatus.PENDING)
                + webhookEventRepository.countByStatus(WebhookEventStatus.PROCESSING);

        return DashboardSummaryResponse.builder()
                .totalInvoices(unpaidInvoices + partialInvoices + paidInvoices + cancelledInvoices)
                .unpaidInvoices(unpaidInvoices)
                .partialInvoices(partialInvoices)
                .paidInvoices(paidInvoices)
                .cancelledInvoices(cancelledInvoices)
                .totalCollectedAmount(collected)
                .totalOverpaidAmount(overpaid)
                .totalWebhookEvents(processedWebhooks + deadLetterWebhooks + pendingWebhooks)
                .processedWebhooks(processedWebhooks)
                .deadLetterWebhooks(deadLetterWebhooks)
                .pendingWebhooks(pendingWebhooks)
                .build();
    }

    private BigDecimal safeScale(BigDecimal value) {
        return (value != null ? value : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }
}
