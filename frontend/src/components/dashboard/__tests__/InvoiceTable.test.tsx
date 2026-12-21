import { describe, it, expect, vi } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import { InvoiceTable } from '../InvoiceTable';
import type { InvoiceResponse } from '../../../types/invoice.types';

describe('InvoiceTable', () => {
  const sampleInvoices: InvoiceResponse[] = [
    {
      id: 1,
      invoiceCode: 'INV-UNPAID',
      customerName: 'Alice',
      totalAmount: 1000000,
      paidAmount: 0,
      overpaidAmount: 0,
      status: 'UNPAID',
      version: 0,
      createdAt: '2026-12-18T08:00:00.000Z',
      updatedAt: '2026-12-18T08:00:00.000Z',
    },
    {
      id: 2,
      invoiceCode: 'INV-PAID',
      customerName: 'Bob',
      totalAmount: 500000,
      paidAmount: 500000,
      overpaidAmount: 0,
      status: 'PAID',
      version: 1,
      createdAt: '2026-12-18T08:00:00.000Z',
      updatedAt: '2026-12-18T08:05:00.000Z',
    },
  ];

  it('shows Cancel button only for UNPAID invoices and triggers view/cancel handlers', () => {
    const onViewTransactions = vi.fn().mockResolvedValue(undefined);
    const onCancelInvoice = vi.fn().mockResolvedValue(true);

    render(
      <InvoiceTable
        invoices={sampleInvoices}
        totalElements={2}
        loading={false}
        cancellingId={null}
        error={null}
        cancelError={null}
        autoRefresh={false}
        onToggleAutoRefresh={vi.fn()}
        onRefresh={vi.fn().mockResolvedValue(undefined)}
        onViewTransactions={onViewTransactions}
        onCancelInvoice={onCancelInvoice}
      />
    );

    const detailButtons = screen.getAllByRole('button', { name: 'Chi tiết' });
    expect(detailButtons).toHaveLength(2);

    const cancelButtons = screen.getAllByRole('button', { name: 'Hủy' });
    expect(cancelButtons).toHaveLength(1);

    fireEvent.click(detailButtons[1]);
    expect(onViewTransactions).toHaveBeenCalledWith(sampleInvoices[1]);

    fireEvent.click(cancelButtons[0]);
    expect(onCancelInvoice).toHaveBeenCalledWith(1);
  });
});
