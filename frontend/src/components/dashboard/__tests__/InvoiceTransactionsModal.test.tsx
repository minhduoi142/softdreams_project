import { describe, it, expect, vi } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import { InvoiceTransactionsModal } from '../InvoiceTransactionsModal';
import type { InvoiceResponse, PaymentTransactionResponse } from '../../../types/invoice.types';

describe('InvoiceTransactionsModal', () => {
  const sampleInvoice: InvoiceResponse = {
    id: 1,
    invoiceCode: 'INV-MODAL-1',
    customerName: 'Alice',
    totalAmount: 1000000,
    paidAmount: 400000,
    overpaidAmount: 0,
    status: 'PARTIAL',
    version: 1,
    createdAt: '2026-12-18T08:00:00.000Z',
    updatedAt: '2026-12-18T08:01:00.000Z',
  };

  const sampleTransactions: PaymentTransactionResponse[] = [
    {
      id: 10,
      invoiceId: 1,
      webhookEventId: 5,
      provider: 'SEPAY',
      externalTxRef: 'FT-999',
      amount: 400000,
      balanceAfter: 400000,
      createdAt: '2026-12-18T08:01:00.000Z',
    },
  ];

  it('renders payment transactions and handles close button', () => {
    const onClose = vi.fn();

    render(
      <InvoiceTransactionsModal
        invoice={sampleInvoice}
        transactions={sampleTransactions}
        loading={false}
        error={null}
        onClose={onClose}
      />
    );

    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(screen.getByText(/INV-MODAL-1/)).toBeInTheDocument();
    expect(screen.getByText('FT-999')).toBeInTheDocument();
    expect(screen.getByText('#5')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Đóng' }));
    expect(onClose).toHaveBeenCalled();
  });
});
