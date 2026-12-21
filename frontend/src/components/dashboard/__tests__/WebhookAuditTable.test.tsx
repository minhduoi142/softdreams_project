import { describe, it, expect, vi } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import { WebhookAuditTable } from '../WebhookAuditTable';
import type { WebhookEventResponse } from '../../../types/webhook.types';

describe('WebhookAuditTable', () => {
  const sampleEvents: WebhookEventResponse[] = [
    {
      id: 1,
      provider: 'SEPAY',
      eventId: 'evt-ok',
      rawPayload: '{"invoiceCode":"INV-1","amount":100}',
      status: 'PROCESSED',
      retryCount: 0,
      errorMessage: null,
      jobId: 'job-1',
      processedAt: '2026-12-16T07:00:00.000Z',
      createdAt: '2026-12-16T07:00:00.000Z',
      updatedAt: '2026-12-16T07:00:00.000Z',
    },
    {
      id: 2,
      provider: 'PAYOS',
      eventId: 'evt-dead',
      rawPayload: '{"invoiceCode":"INV-404","amount":200}',
      status: 'DEAD_LETTER',
      retryCount: 2,
      errorMessage: 'Invoice not found',
      jobId: 'job-2',
      processedAt: '2026-12-16T07:05:00.000Z',
      createdAt: '2026-12-16T07:05:00.000Z',
      updatedAt: '2026-12-16T07:05:00.000Z',
    },
  ];

  it('shows Replay button only for DEAD_LETTER events and triggers onReplay', () => {
    const onReplay = vi.fn().mockResolvedValue(undefined);
    const onStatusFilterChange = vi.fn();
    const onToggleAutoRefresh = vi.fn();
    const onRefresh = vi.fn().mockResolvedValue(undefined);

    render(
      <WebhookAuditTable
        events={sampleEvents}
        totalElements={2}
        statusFilter="ALL"
        loading={false}
        replayingId={null}
        error={null}
        autoRefresh={false}
        onStatusFilterChange={onStatusFilterChange}
        onToggleAutoRefresh={onToggleAutoRefresh}
        onRefresh={onRefresh}
        onReplay={onReplay}
      />
    );

    const replayButtons = screen.getAllByRole('button', { name: 'Replay' });
    expect(replayButtons).toHaveLength(1);

    fireEvent.click(replayButtons[0]);
    expect(onReplay).toHaveBeenCalledWith(2);

    fireEvent.change(screen.getByLabelText('Lọc trạng thái webhook'), {
      target: { value: 'DEAD_LETTER' },
    });
    expect(onStatusFilterChange).toHaveBeenCalledWith('DEAD_LETTER');
  });

  it('displays actionError when replay fails', () => {
    render(
      <WebhookAuditTable
        events={sampleEvents}
        totalElements={2}
        statusFilter="ALL"
        loading={false}
        replayingId={null}
        error={null}
        actionError="Only DEAD_LETTER webhook events can be replayed"
        autoRefresh={false}
        onStatusFilterChange={vi.fn()}
        onToggleAutoRefresh={vi.fn()}
        onRefresh={vi.fn().mockResolvedValue(undefined)}
        onReplay={vi.fn().mockResolvedValue(undefined)}
      />
    );

    expect(screen.getByText('Only DEAD_LETTER webhook events can be replayed')).toBeInTheDocument();
  });

  it('supports provider filter, dynamic search submit, invalid date range check, and reset', () => {
    const onProviderFilterChange = vi.fn();
    const onApplySearch = vi.fn();
    const onResetFilters = vi.fn();

    render(
      <WebhookAuditTable
        events={sampleEvents}
        totalElements={2}
        statusFilter="ALL"
        providerFilter="ALL"
        loading={false}
        replayingId={null}
        error={null}
        autoRefresh={false}
        onStatusFilterChange={vi.fn()}
        onProviderFilterChange={onProviderFilterChange}
        onApplySearch={onApplySearch}
        onResetFilters={onResetFilters}
        onToggleAutoRefresh={vi.fn()}
        onRefresh={vi.fn().mockResolvedValue(undefined)}
        onReplay={vi.fn().mockResolvedValue(undefined)}
      />
    );

    fireEvent.change(screen.getByLabelText('Lọc cổng thanh toán'), {
      target: { value: 'PAYOS' },
    });
    expect(onProviderFilterChange).toHaveBeenCalledWith('PAYOS');

    fireEvent.change(screen.getByLabelText('Tìm theo Event ID'), {
      target: { value: 'evt-dead' },
    });
    fireEvent.change(screen.getByLabelText('Từ thời gian'), {
      target: { value: '2026-12-17T10:00' },
    });
    fireEvent.change(screen.getByLabelText('Đến thời gian'), {
      target: { value: '2026-12-16T10:00' },
    });

    fireEvent.click(screen.getByRole('button', { name: 'Tìm kiếm' }));
    expect(screen.getByText(/không được lớn hơn đến ngày/i)).toBeInTheDocument();
    expect(onApplySearch).not.toHaveBeenCalled();

    fireEvent.change(screen.getByLabelText('Đến thời gian'), {
      target: { value: '2026-12-18T10:00' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Tìm kiếm' }));
    expect(onApplySearch).toHaveBeenCalledWith({
      eventId: 'evt-dead',
      fromDate: '2026-12-17T10:00',
      toDate: '2026-12-18T10:00',
    });

    fireEvent.click(screen.getByRole('button', { name: 'Xóa lọc' }));
    expect(onResetFilters).toHaveBeenCalled();
  });
});
