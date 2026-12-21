import { describe, it, expect, beforeEach, vi } from 'vitest';
import { checkoutService } from '../checkoutService';
import axiosClient from '../axiosClient';

describe('checkoutService', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('getPackages unwraps EasyBooks packages from ApiResponse', async () => {
    vi.spyOn(axiosClient, 'get').mockResolvedValue({
      status: 200,
      message: 'OK',
      data: [
        {
          code: 'EASYBOOKS_HKD',
          name: 'EasyBooks Hộ Kinh Doanh',
          billingCycle: '1 năm',
          price: 500000,
          description: 'Gói hộ kinh doanh',
        },
      ],
      timestamp: '2026-12-18T10:00:00Z',
      errors: null,
    });

    const result = await checkoutService.getPackages();
    expect(result).toHaveLength(1);
    expect(result[0].code).toBe('EASYBOOKS_HKD');
  });

  it('createOrder posts packageCode to /checkout/orders', async () => {
    const spy = vi.spyOn(axiosClient, 'post').mockResolvedValue({
      status: 201,
      message: 'Created',
      data: {
        id: 1,
        invoiceCode: 'EB-12345678',
        customerName: 'Cong ty ABC',
        servicePackageCode: 'EASYBOOKS_PRO',
        servicePackageName: 'EasyBooks Doanh Nghiệp Pro',
        totalAmount: 3000000,
        paidAmount: 0,
        overpaidAmount: 0,
        status: 'UNPAID',
        version: 0,
        createdAt: '2026-12-18T10:00:00Z',
        updatedAt: '2026-12-18T10:00:00Z',
      },
      timestamp: '2026-12-18T10:00:00Z',
      errors: null,
    });

    const res = await checkoutService.createOrder({
      packageCode: 'EASYBOOKS_PRO',
      customerName: 'Cong ty ABC',
    });

    expect(spy).toHaveBeenCalledWith('/checkout/orders', {
      packageCode: 'EASYBOOKS_PRO',
      customerName: 'Cong ty ABC',
    });
    expect(res.invoiceCode).toBe('EB-12345678');
  });

  it('payOrder posts provider and optional amount to /checkout/orders/{id}/pay', async () => {
    const spy = vi.spyOn(axiosClient, 'post').mockResolvedValue({
      status: 202,
      message: 'Dispatched',
      data: {
        invoiceCode: 'EB-12345678',
        provider: 'SEPAY',
        eventId: 'evt_eb_1',
        amount: 3000000,
        transactionRef: 'EB-TX-1',
        ackStatus: 'ACCEPTED',
        message: 'Dispatched',
      },
      timestamp: '2026-12-18T10:00:00Z',
      errors: null,
    });

    const res = await checkoutService.payOrder(1, { provider: 'SEPAY' });

    expect(spy).toHaveBeenCalledWith('/checkout/orders/1/pay', { provider: 'SEPAY' });
    expect(res.ackStatus).toBe('ACCEPTED');
  });
});
