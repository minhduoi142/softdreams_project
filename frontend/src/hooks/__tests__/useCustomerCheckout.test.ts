import { describe, it, expect, beforeEach, vi } from 'vitest';
import { renderHook, act, waitFor } from '@testing-library/react';
import { useCustomerCheckout } from '../useCustomerCheckout';
import { checkoutService } from '../../services/checkoutService';
import { invoiceService } from '../../services/invoiceService';

describe('useCustomerCheckout', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    vi.spyOn(checkoutService, 'getPackages').mockResolvedValue([
      {
        code: 'EASYBOOKS_HKD',
        name: 'EasyBooks Hộ Kinh Doanh',
        billingCycle: '1 năm',
        price: 500000,
        description: 'Gói cơ bản',
      },
    ]);
    vi.spyOn(invoiceService, 'getInvoices').mockResolvedValue({
      content: [
        {
          id: 10,
          invoiceCode: 'EB-1001',
          customerName: 'EasyBooks Customer',
          servicePackageCode: 'EASYBOOKS_HKD',
          servicePackageName: 'EasyBooks Hộ Kinh Doanh',
          totalAmount: 500000,
          paidAmount: 0,
          overpaidAmount: 0,
          status: 'UNPAID',
          version: 0,
          createdAt: '2026-12-18T10:00:00Z',
          updatedAt: '2026-12-18T10:00:00Z',
        },
      ],
      page: 0,
      size: 50,
      totalElements: 1,
      totalPages: 1,
      first: true,
      last: true,
    });
  });

  it('loads packages and user invoices, creates order and dispatches mock pay webhook', async () => {
    const createSpy = vi.spyOn(checkoutService, 'createOrder').mockResolvedValue({
      id: 11,
      invoiceCode: 'EB-1002',
      customerName: 'EasyBooks Customer',
      servicePackageCode: 'EASYBOOKS_HKD',
      servicePackageName: 'EasyBooks Hộ Kinh Doanh',
      totalAmount: 500000,
      paidAmount: 0,
      overpaidAmount: 0,
      status: 'UNPAID',
      version: 0,
      createdAt: '2026-12-18T10:05:00Z',
      updatedAt: '2026-12-18T10:05:00Z',
    });

    const paySpy = vi.spyOn(checkoutService, 'payOrder').mockResolvedValue({
      invoiceCode: 'EB-1001',
      provider: 'SEPAY',
      eventId: 'evt_eb_abc',
      amount: 500000,
      transactionRef: 'EB-TX-ABC',
      ackStatus: 'ACCEPTED',
      message: 'Mock payment webhook signed & dispatched',
    });

    const { result } = renderHook(() => useCustomerCheckout());

    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.packages).toHaveLength(1);
    expect(result.current.invoices).toHaveLength(1);

    await act(async () => {
      await result.current.createOrder({ packageCode: 'EASYBOOKS_HKD' });
    });
    expect(createSpy).toHaveBeenCalledWith({ packageCode: 'EASYBOOKS_HKD' });

    await act(async () => {
      await result.current.payOrder(10, { provider: 'SEPAY' });
    });
    expect(paySpy).toHaveBeenCalledWith(10, { provider: 'SEPAY' });
    expect(result.current.lastPaymentResult?.eventId).toBe('evt_eb_abc');
  });
});
