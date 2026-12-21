import { describe, it, expect, vi, beforeEach } from 'vitest';
import { renderHook, waitFor, act } from '@testing-library/react';
import { useInvoices } from '../useInvoices';
import { invoiceService } from '../../services/invoiceService';
import type { InvoiceResponse } from '../../types/invoice.types';

describe('useInvoices', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('loads invoices on mount and refreshes after createInvoice', async () => {
    const sampleInvoice: InvoiceResponse = {
      id: 1,
      invoiceCode: 'INV-1',
      customerName: 'Alice',
      totalAmount: 500000,
      paidAmount: 0,
      overpaidAmount: 0,
      status: 'UNPAID',
      version: 0,
      createdAt: '2026-12-16T07:00:00.000Z',
      updatedAt: '2026-12-16T07:00:00.000Z',
    };

    const getSpy = vi
      .spyOn(invoiceService, 'getInvoices')
      .mockResolvedValueOnce({
        content: [],
        page: 0,
        size: 20,
        totalElements: 0,
        totalPages: 0,
        first: true,
        last: true,
      })
      .mockResolvedValueOnce({
        content: [sampleInvoice],
        page: 0,
        size: 20,
        totalElements: 1,
        totalPages: 1,
        first: true,
        last: true,
      });

    vi.spyOn(invoiceService, 'createInvoice').mockResolvedValueOnce(sampleInvoice);

    const { result } = renderHook(() => useInvoices());

    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.invoices).toHaveLength(0);

    let created = false;
    await act(async () => {
      created = await result.current.createInvoice({
        invoiceCode: 'INV-1',
        customerName: 'Alice',
        totalAmount: 500000,
      });
    });

    expect(created).toBe(true);
    expect(getSpy).toHaveBeenCalledTimes(2);
    expect(result.current.invoices).toEqual([sampleInvoice]);
  });

  it('preserves createError even after polling refresh succeeds', async () => {
    const emptyPage = {
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    };

    vi.spyOn(invoiceService, 'getInvoices').mockResolvedValue(emptyPage);
    vi.spyOn(invoiceService, 'createInvoice').mockRejectedValueOnce(
      new Error('Invoice code already exists: INV-DUP')
    );

    const { result } = renderHook(() => useInvoices());
    await waitFor(() => expect(result.current.loading).toBe(false));

    let created = true;
    await act(async () => {
      created = await result.current.createInvoice({
        invoiceCode: 'INV-DUP',
        customerName: 'Alice',
        totalAmount: 500000,
      });
    });

    expect(created).toBe(false);
    expect(result.current.createError).toBe('Invoice code already exists: INV-DUP');

    await act(async () => {
      await result.current.refresh();
    });

    expect(result.current.createError).toBe('Invoice code already exists: INV-DUP');
  });

  it('cancels invoice and preserves cancelError when polling succeeds', async () => {
    const emptyPage = {
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    };

    vi.spyOn(invoiceService, 'getInvoices').mockResolvedValue(emptyPage);
    vi.spyOn(invoiceService, 'cancelInvoice').mockRejectedValueOnce(
      new Error('Only UNPAID invoices can be cancelled')
    );

    const { result } = renderHook(() => useInvoices());
    await waitFor(() => expect(result.current.loading).toBe(false));

    let ok = true;
    await act(async () => {
      ok = await result.current.cancelInvoice(77);
    });

    expect(ok).toBe(false);
    expect(result.current.cancelError).toBe('Only UNPAID invoices can be cancelled');

    await act(async () => {
      await result.current.refresh();
    });

    expect(result.current.cancelError).toBe('Only UNPAID invoices can be cancelled');
  });
});
