import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import { DashboardPage } from '../DashboardPage';
import { dashboardService } from '../../services/dashboardService';
import { invoiceService } from '../../services/invoiceService';
import { webhookAdminService } from '../../services/webhookAdminService';

describe('DashboardPage', () => {
  beforeEach(() => {
    vi.spyOn(dashboardService, 'getSummary').mockResolvedValue({
      totalInvoices: 0,
      unpaidInvoices: 0,
      partialInvoices: 0,
      paidInvoices: 0,
      cancelledInvoices: 0,
      totalCollectedAmount: 0,
      totalOverpaidAmount: 0,
      totalWebhookEvents: 0,
      processedWebhooks: 0,
      deadLetterWebhooks: 0,
      pendingWebhooks: 0,
    });
    vi.spyOn(invoiceService, 'getInvoices').mockResolvedValue({
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });
    vi.spyOn(webhookAdminService, 'getWebhooks').mockResolvedValue({
      content: [],
      page: 0,
      size: 20,
      totalElements: 0,
      totalPages: 0,
      first: true,
      last: true,
    });
  });

  it('renders all 3 operational dashboard sections', async () => {
    render(<DashboardPage />);

    expect(
      screen.getByRole('heading', { name: /idempotent payment & invoice webhook engine/i })
    ).toBeInTheDocument();
    expect(screen.getByLabelText('Dashboard KPI Summary')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /tạo hóa đơn mẫu/i })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /giả lập ký & bắn webhook/i })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /theo dõi hóa đơn/i })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /audit log webhook/i })).toBeInTheDocument();

    await waitFor(() => {
      expect(dashboardService.getSummary).toHaveBeenCalled();
      expect(invoiceService.getInvoices).toHaveBeenCalled();
      expect(webhookAdminService.getWebhooks).toHaveBeenCalled();
    });
  });

  it('renders operator badge and triggers logout and revokeAll callbacks', async () => {
    const onLogout = vi.fn();
    const onRevokeAll = vi.fn();

    render(
      <DashboardPage
        user={{ username: 'admin', fullName: 'System Administrator', role: 'ROLE_ADMIN' }}
        onLogout={onLogout}
        onRevokeAll={onRevokeAll}
      />
    );

    expect(screen.getByText('admin (ROLE_ADMIN)')).toBeInTheDocument();
    screen.getByRole('button', { name: /đăng xuất/i }).click();
    screen.getByRole('button', { name: /thu hồi tất cả phiên/i }).click();

    expect(onLogout).toHaveBeenCalledTimes(1);
    expect(onRevokeAll).toHaveBeenCalledTimes(1);
  });
});
