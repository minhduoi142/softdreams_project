import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import App from '../App';
import { authService } from '../services/authService';
import { ACCESS_TOKEN_KEY } from '../services/axiosClient';
import { checkoutService } from '../services/checkoutService';
import { dashboardService } from '../services/dashboardService';
import { invoiceService } from '../services/invoiceService';
import { webhookAdminService } from '../services/webhookAdminService';

describe('App', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();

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
    vi.spyOn(checkoutService, 'getPackages').mockResolvedValue([]);
  });

  it('renders LoginPage when no token is present', () => {
    render(<App />);

    expect(
      screen.getByRole('heading', { name: /webhook engine operator login/i })
    ).toBeInTheDocument();
  });

  it('renders Admin DashboardPage when ROLE_ADMIN session validates', async () => {
    localStorage.setItem(ACCESS_TOKEN_KEY, 'valid-admin-jwt');
    vi.spyOn(authService, 'getMe').mockResolvedValue({
      status: 200,
      message: 'Success',
      data: { username: 'admin', fullName: 'System Administrator', role: 'ROLE_ADMIN' },
      timestamp: '2026-12-18T10:00:00Z',
      errors: null,
    });

    render(<App />);

    await waitFor(() => {
      expect(
        screen.getByRole('heading', { name: /idempotent payment & invoice webhook engine/i })
      ).toBeInTheDocument();
    });
  });

  it('renders CustomerPortalPage when ROLE_USER session validates', async () => {
    localStorage.setItem(ACCESS_TOKEN_KEY, 'valid-user-jwt');
    vi.spyOn(authService, 'getMe').mockResolvedValue({
      status: 200,
      message: 'Success',
      data: { username: 'user', fullName: 'EasyBooks Demo Customer', role: 'ROLE_USER' },
      timestamp: '2026-12-18T10:00:00Z',
      errors: null,
    });

    render(<App />);

    await waitFor(() => {
      expect(
        screen.getByRole('heading', { name: /easybooks customer portal/i })
      ).toBeInTheDocument();
    });
  });
});
