import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import { DashboardSummaryCards } from '../DashboardSummaryCards';
import type { DashboardSummaryResponse } from '../../../types/dashboard.types';

describe('DashboardSummaryCards', () => {
  it('renders aggregated KPI metrics', () => {
    const summary: DashboardSummaryResponse = {
      totalInvoices: 10,
      unpaidInvoices: 2,
      partialInvoices: 3,
      paidInvoices: 4,
      cancelledInvoices: 1,
      totalCollectedAmount: 2500000,
      totalOverpaidAmount: 100000,
      totalWebhookEvents: 15,
      processedWebhooks: 12,
      deadLetterWebhooks: 2,
      pendingWebhooks: 1,
    };

    render(<DashboardSummaryCards summary={summary} loading={false} error={null} />);

    expect(screen.getByText('10')).toBeInTheDocument();
    expect(screen.getByText('12 / 15')).toBeInTheDocument();
    expect(screen.getByText('2')).toBeInTheDocument();
    expect(screen.getByText(/PAID: 4/)).toBeInTheDocument();
  });
});
