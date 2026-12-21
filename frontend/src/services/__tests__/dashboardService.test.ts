import { describe, it, expect, vi } from 'vitest';
import axiosClient from '../axiosClient';
import { dashboardService } from '../dashboardService';
import type { ApiResponse } from '../../types/api.types';
import type { DashboardSummaryResponse } from '../../types/dashboard.types';

describe('dashboardService', () => {
  it('getSummary fetches /admin/summary and unwraps data', async () => {
    const mockSummary: DashboardSummaryResponse = {
      totalInvoices: 5,
      unpaidInvoices: 1,
      partialInvoices: 1,
      paidInvoices: 2,
      cancelledInvoices: 1,
      totalCollectedAmount: 1500000,
      totalOverpaidAmount: 50000,
      totalWebhookEvents: 7,
      processedWebhooks: 5,
      deadLetterWebhooks: 1,
      pendingWebhooks: 1,
    };

    const getSpy = vi.spyOn(axiosClient, 'get').mockResolvedValueOnce({
      status: 200,
      message: 'Dashboard summary retrieved successfully',
      data: mockSummary,
      timestamp: '2026-12-18T08:00:00.000Z',
      errors: null,
    } satisfies ApiResponse<DashboardSummaryResponse>);

    const result = await dashboardService.getSummary();

    expect(getSpy).toHaveBeenCalledWith('/admin/summary');
    expect(result).toEqual(mockSummary);
  });
});
