import { describe, it, expect, vi, beforeEach } from 'vitest';
import { renderHook, waitFor, act } from '@testing-library/react';
import { useWebhookAudit } from '../useWebhookAudit';
import { webhookAdminService } from '../../services/webhookAdminService';

describe('useWebhookAudit', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('sends dynamic filter parameters (status, provider, eventId, fromDate, toDate) and resets cleanly', async () => {
    const emptyPage = {
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    };

    const getSpy = vi.spyOn(webhookAdminService, 'getWebhooks').mockResolvedValue(emptyPage);

    const { result } = renderHook(() => useWebhookAudit());
    await waitFor(() => expect(result.current.loading).toBe(false));

    act(() => {
      result.current.setStatusFilter('DEAD_LETTER');
      result.current.setProviderFilter('SEPAY');
      result.current.applySearchFilters({
        eventId: ' evt-dynamic-1 ',
        fromDate: '2026-12-16T00:00',
        toDate: '2026-12-17T12:00',
      });
    });

    await waitFor(() => {
      const lastCall = getSpy.mock.calls[getSpy.mock.calls.length - 1]?.[0];
      expect(lastCall).toMatchObject({
        status: 'DEAD_LETTER',
        provider: 'SEPAY',
        eventId: 'evt-dynamic-1',
      });
      expect(lastCall?.fromDate).toMatch(/Z$/);
      expect(lastCall?.toDate).toMatch(/Z$/);
    });

    act(() => {
      result.current.resetFilters();
    });

    await waitFor(() => {
      const lastCall = getSpy.mock.calls[getSpy.mock.calls.length - 1]?.[0];
      expect(lastCall).toMatchObject({
        status: undefined,
        provider: undefined,
        eventId: undefined,
        fromDate: undefined,
        toDate: undefined,
      });
    });
  });
});
