import { describe, it, expect, vi } from 'vitest';
import axiosClient from '../axiosClient';
import { webhookAdminService } from '../webhookAdminService';
import type { ApiResponse, PageResponse } from '../../types/api.types';
import type { WebhookEventResponse } from '../../types/webhook.types';

describe('webhookAdminService', () => {
  it('getWebhooks fetches paginated webhook events', async () => {
    const pageData: PageResponse<WebhookEventResponse> = {
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    };

    const getSpy = vi.spyOn(axiosClient, 'get').mockResolvedValueOnce({
      status: 200,
      message: 'Webhook events retrieved successfully',
      data: pageData,
      timestamp: '2026-12-16T07:00:00.000Z',
      errors: null,
    } satisfies ApiResponse<PageResponse<WebhookEventResponse>>);

    const result = await webhookAdminService.getWebhooks({
      status: 'DEAD_LETTER',
      provider: 'SEPAY',
      eventId: 'evt-target',
      fromDate: '2026-12-16T00:00:00Z',
      toDate: '2026-12-17T00:00:00Z',
    });

    expect(getSpy).toHaveBeenCalledWith('/admin/webhooks', {
      params: {
        status: 'DEAD_LETTER',
        provider: 'SEPAY',
        eventId: 'evt-target',
        fromDate: '2026-12-16T00:00:00Z',
        toDate: '2026-12-17T00:00:00Z',
      },
    });
    expect(result).toEqual(pageData);
  });

  it('replayWebhook posts to /admin/webhooks/:id/replay', async () => {
    const mockEvent: WebhookEventResponse = {
      id: 42,
      provider: 'SEPAY',
      eventId: 'evt-42',
      rawPayload: '{"invoiceCode":"INV-1","amount":1000}',
      status: 'PENDING',
      retryCount: 0,
      errorMessage: null,
      jobId: 'job-123',
      processedAt: null,
      createdAt: '2026-12-16T07:00:00.000Z',
      updatedAt: '2026-12-16T07:01:00.000Z',
    };

    const postSpy = vi.spyOn(axiosClient, 'post').mockResolvedValueOnce({
      status: 202,
      message: 'Webhook event queued for replay',
      data: mockEvent,
      timestamp: '2026-12-16T07:01:00.000Z',
      errors: null,
    } satisfies ApiResponse<WebhookEventResponse>);

    const result = await webhookAdminService.replayWebhook(42);

    expect(postSpy).toHaveBeenCalledWith('/admin/webhooks/42/replay');
    expect(result).toEqual(mockEvent);
  });
});
