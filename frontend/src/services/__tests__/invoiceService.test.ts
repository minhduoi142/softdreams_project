import { describe, it, expect, vi } from 'vitest';
import axiosClient from '../axiosClient';
import { invoiceService } from '../invoiceService';
import type { ApiResponse, PageResponse } from '../../types/api.types';
import type {
  CreateInvoiceRequest,
  InvoiceResponse,
  PaymentTransactionResponse,
} from '../../types/invoice.types';

describe('invoiceService', () => {
  it('createInvoice posts payload and returns InvoiceResponse', async () => {
    const request: CreateInvoiceRequest = {
      invoiceCode: 'INV-001',
      customerName: 'Alice',
      totalAmount: 1000000,
    };

    const mockInvoice: InvoiceResponse = {
      id: 1,
      invoiceCode: 'INV-001',
      customerName: 'Alice',
      totalAmount: 1000000,
      paidAmount: 0,
      overpaidAmount: 0,
      status: 'UNPAID',
      version: 0,
      createdAt: '2026-12-16T07:00:00.000Z',
      updatedAt: '2026-12-16T07:00:00.000Z',
    };

    const postSpy = vi.spyOn(axiosClient, 'post').mockResolvedValueOnce({
      status: 201,
      message: 'Invoice created successfully',
      data: mockInvoice,
      timestamp: '2026-12-16T07:00:00.000Z',
      errors: null,
    } satisfies ApiResponse<InvoiceResponse>);

    const result = await invoiceService.createInvoice(request);

    expect(postSpy).toHaveBeenCalledWith('/invoices', request);
    expect(result).toEqual(mockInvoice);
  });

  it('getInvoices requests paginated list with optional status filter', async () => {
    const pageData: PageResponse<InvoiceResponse> = {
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
      message: 'Invoices retrieved successfully',
      data: pageData,
      timestamp: '2026-12-16T07:00:00.000Z',
      errors: null,
    } satisfies ApiResponse<PageResponse<InvoiceResponse>>);

    const result = await invoiceService.getInvoices({ page: 0, size: 20, status: 'PARTIAL' });

    expect(getSpy).toHaveBeenCalledWith('/invoices', { params: { page: 0, size: 20, status: 'PARTIAL' } });
    expect(result).toEqual(pageData);
  });

  it('getInvoiceTransactions requests /invoices/:id/transactions', async () => {
    const mockTx: PaymentTransactionResponse[] = [
      {
        id: 1,
        invoiceId: 10,
        webhookEventId: 3,
        provider: 'SEPAY',
        externalTxRef: 'FT-123',
        amount: 400000,
        balanceAfter: 400000,
        createdAt: '2026-12-18T08:00:00.000Z',
      },
    ];

    const getSpy = vi.spyOn(axiosClient, 'get').mockResolvedValueOnce({
      status: 200,
      message: 'Invoice transactions retrieved successfully',
      data: mockTx,
      timestamp: '2026-12-18T08:00:00.000Z',
      errors: null,
    } satisfies ApiResponse<PaymentTransactionResponse[]>);

    const result = await invoiceService.getInvoiceTransactions(10);

    expect(getSpy).toHaveBeenCalledWith('/invoices/10/transactions');
    expect(result).toEqual(mockTx);
  });

  it('cancelInvoice patches /invoices/:id/cancel', async () => {
    const cancelled: InvoiceResponse = {
      id: 10,
      invoiceCode: 'INV-10',
      customerName: 'Bob',
      totalAmount: 500000,
      paidAmount: 0,
      overpaidAmount: 0,
      status: 'CANCELLED',
      version: 1,
      createdAt: '2026-12-18T08:00:00.000Z',
      updatedAt: '2026-12-18T08:01:00.000Z',
    };

    const patchSpy = vi.spyOn(axiosClient, 'patch').mockResolvedValueOnce({
      status: 200,
      message: 'Invoice cancelled successfully',
      data: cancelled,
      timestamp: '2026-12-18T08:01:00.000Z',
      errors: null,
    } satisfies ApiResponse<InvoiceResponse>);

    const result = await invoiceService.cancelInvoice(10);

    expect(patchSpy).toHaveBeenCalledWith('/invoices/10/cancel');
    expect(result.status).toBe('CANCELLED');
  });
});
