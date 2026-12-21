import { describe, it, expect, vi, beforeEach } from 'vitest';
import { renderHook, waitFor } from '@testing-library/react';
import { useDashboardSummary } from '../useDashboardSummary';
import { dashboardService } from '../../services/dashboardService';
import type { DashboardSummaryResponse } from '../../types/dashboard.types';

describe('useDashboardSummary', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('loads summary KPIs on mount', async () => {
    const mockSummary: DashboardSummaryResponse = {
      totalInvoices: 4,
      unpaidInvoices: 1,
      partialInvoices: 1,
      paidInvoices: 2,
      cancelledInvoices: 0,
      totalCollectedAmount: 900000,
      totalOverpaidAmount: 0,
      totalWebhookEvents: 5,
      processedWebhooks: 4,
      deadLetterWebhooks: 1,
      pendingWebhooks: 0,
    };

    vi.spyOn(dashboardService, 'getSummary').mockResolvedValueOnce(mockSummary);

    const { result } = renderHook(() => useDashboardSummary(false));

    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.summary).toEqual(mockSummary);
    expect(result.current.error).toBeNull();
  });
});
