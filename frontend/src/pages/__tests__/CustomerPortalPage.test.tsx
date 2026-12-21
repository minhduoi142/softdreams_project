import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { CustomerPortalPage } from '../CustomerPortalPage';
import { checkoutService } from '../../services/checkoutService';
import { invoiceService } from '../../services/invoiceService';

describe('CustomerPortalPage', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
    vi.spyOn(checkoutService, 'getPackages').mockResolvedValue([
      {
        code: 'EASYBOOKS_STARTER',
        name: 'EasyBooks Doanh Nghiệp Starter',
        billingCycle: '1 năm',
        price: 1500000,
        description: 'Gói starter cho doanh nghiệp',
      },
    ]);
    vi.spyOn(invoiceService, 'getInvoices').mockResolvedValue({
      content: [
        {
          id: 5,
          invoiceCode: 'EB-99887766',
          customerName: 'Cong ty XYZ',
          servicePackageCode: 'EASYBOOKS_STARTER',
          servicePackageName: 'EasyBooks Doanh Nghiệp Starter',
          totalAmount: 1500000,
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

  it('renders EasyBooks packages, buys a package and pays via mock gateway modal', async () => {
    const createOrderSpy = vi.spyOn(checkoutService, 'createOrder').mockResolvedValue({
      id: 6,
      invoiceCode: 'EB-11223344',
      customerName: 'Cong ty XYZ',
      servicePackageCode: 'EASYBOOKS_STARTER',
      servicePackageName: 'EasyBooks Doanh Nghiệp Starter',
      totalAmount: 1500000,
      paidAmount: 0,
      overpaidAmount: 0,
      status: 'UNPAID',
      version: 0,
      createdAt: '2026-12-18T10:01:00Z',
      updatedAt: '2026-12-18T10:01:00Z',
    });

    const payOrderSpy = vi.spyOn(checkoutService, 'payOrder').mockResolvedValue({
      invoiceCode: 'EB-99887766',
      provider: 'SEPAY',
      eventId: 'evt_eb_pay01',
      amount: 1500000,
      transactionRef: 'EB-TX-PAY01',
      ackStatus: 'ACCEPTED',
      message: 'Mock payment webhook signed & dispatched',
    });

    render(
      <CustomerPortalPage
        user={{ username: 'user', fullName: 'Cong ty XYZ', role: 'ROLE_USER' }}
        onLogout={vi.fn()}
      />
    );

    await waitFor(() => {
      expect(screen.getAllByText('EasyBooks Doanh Nghiệp Starter').length).toBeGreaterThanOrEqual(1);
    });

    fireEvent.click(screen.getByRole('button', { name: /mua gói ngay/i }));
    await waitFor(() => {
      expect(createOrderSpy).toHaveBeenCalledWith({
        packageCode: 'EASYBOOKS_STARTER',
        customerName: 'Cong ty XYZ',
      });
    });

    fireEvent.click(screen.getByRole('button', { name: /^thanh toán$/i }));
    expect(screen.getByRole('dialog', { name: /thanh toán hóa đơn easybooks/i })).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /xác nhận thanh toán/i }));
    await waitFor(() => {
      expect(payOrderSpy).toHaveBeenCalledWith(5, { provider: 'SEPAY', amount: undefined });
      expect(screen.getByRole('status')).toHaveTextContent('evt_eb_pay01');
    });
  });
});
