import { FormEvent, useState } from 'react';
import { StatusBadge } from '../components/common/StatusBadge';
import { InvoiceTransactionsModal } from '../components/dashboard/InvoiceTransactionsModal';
import { useCustomerCheckout } from '../hooks/useCustomerCheckout';
import { useInvoiceTransactions } from '../hooks/useInvoiceTransactions';
import type { UserProfileResponse } from '../types/auth.types';
import type { InvoiceResponse } from '../types/invoice.types';
import type { PaymentProvider } from '../types/webhook.types';
import { formatCurrency, formatDateTime } from '../utils/formatters';

interface CustomerPortalPageProps {
  user: UserProfileResponse;
  authSubmitting?: boolean;
  onLogout: () => Promise<void> | void;
  onRevokeAll?: () => Promise<void> | void;
}

export function CustomerPortalPage({
  user,
  authSubmitting = false,
  onLogout,
  onRevokeAll,
}: CustomerPortalPageProps) {
  const {
    packages,
    invoices,
    loading,
    creatingPackageCode,
    payingInvoiceId,
    cancellingId,
    error,
    actionError,
    lastPaymentResult,
    refreshAll,
    createOrder,
    payOrder,
    cancelOrder,
    clearMessages,
  } = useCustomerCheckout();

  const {
    selectedInvoice,
    transactions,
    loading: txLoading,
    error: txError,
    openTransactions,
    closeTransactions,
  } = useInvoiceTransactions();

  const [customerName, setCustomerName] = useState(user.fullName || user.username);
  const [payingTarget, setPayingTarget] = useState<InvoiceResponse | null>(null);
  const [provider, setProvider] = useState<PaymentProvider>('SEPAY');
  const [payMode, setPayMode] = useState<'full' | 'partial'>('full');
  const [partialAmount, setPartialAmount] = useState<string>('');

  const handleBuyPackage = async (packageCode: string) => {
    clearMessages();
    await createOrder({
      packageCode,
      customerName: customerName.trim() || undefined,
    });
  };

  const openPaymentModal = (invoice: InvoiceResponse) => {
    clearMessages();
    const remaining = Math.max(0, invoice.totalAmount - invoice.paidAmount);
    setPayingTarget(invoice);
    setProvider('SEPAY');
    setPayMode('full');
    setPartialAmount(String(Math.max(1000, Math.round(remaining / 2))));
  };

  const closePaymentModal = () => {
    setPayingTarget(null);
  };

  const handleConfirmPayment = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!payingTarget) {
      return;
    }
    const parsedPartial = Number(partialAmount);
    const amount = payMode === 'partial' && parsedPartial > 0 ? parsedPartial : undefined;
    const result = await payOrder(payingTarget.id, { provider, amount });
    if (result) {
      setPayingTarget(null);
    }
  };

  return (
    <div className="dashboard-container">
      <header className="dashboard-header">
        <div>
          <h1>EasyBooks Customer Portal</h1>
          <p className="muted-text">
            Chọn gói phần mềm kế toán EasyBooks, tạo hóa đơn và kích hoạt thanh toán qua Mock Webhook Gateway
          </p>
        </div>
        <div className="dashboard-user-bar">
          <span className="user-pill">
            {user.fullName || user.username} ({user.role})
          </span>
          {onRevokeAll && (
            <button
              type="button"
              className="btn-secondary btn-sm"
              onClick={onRevokeAll}
              disabled={authSubmitting}
            >
              Thu hồi tất cả phiên
            </button>
          )}
          <button
            type="button"
            className="btn-danger-outline btn-sm"
            onClick={onLogout}
            disabled={authSubmitting}
          >
            Đăng xuất
          </button>
        </div>
      </header>

      <section className="card" aria-labelledby="easybooks-packages-heading">
        <div className="section-header">
          <div>
            <h2 id="easybooks-packages-heading">Gói dịch vụ kế toán EasyBooks</h2>
            <p className="muted-text">
              Chọn 1 gói phù hợp để tạo hóa đơn điện tử UNPAID ngay lập tức.
            </p>
          </div>
          <label className="field portal-customer-input">
            <span>Tên đơn vị / Khách hàng</span>
            <input
              type="text"
              value={customerName}
              onChange={(e) => setCustomerName(e.target.value)}
              placeholder="Tên doanh nghiệp xuất hóa đơn"
            />
          </label>
        </div>

        {error && (
          <div className="alert-error" role="alert">
            {error}
          </div>
        )}

        <div className="packages-grid">
          {packages.map((pkg) => (
            <article key={pkg.code} className="package-card">
              <div className="package-card-head">
                <span className="package-cycle">{pkg.billingCycle}</span>
                <h3>{pkg.name}</h3>
              </div>
              <div className="package-price">{formatCurrency(pkg.price)}</div>
              <p className="muted-text package-desc">{pkg.description}</p>
              <button
                type="button"
                className="btn-primary"
                disabled={creatingPackageCode === pkg.code}
                onClick={() => void handleBuyPackage(pkg.code)}
              >
                {creatingPackageCode === pkg.code ? 'Đang tạo đơn...' : 'Mua gói ngay'}
              </button>
            </article>
          ))}
        </div>
      </section>

      {lastPaymentResult && (
        <div className="alert-success" role="status">
          <strong>Mock Webhook đã bắn thành công!</strong> Event{' '}
          <code>{lastPaymentResult.eventId}</code> ({lastPaymentResult.provider}) · Số tiền:{' '}
          <strong>{formatCurrency(lastPaymentResult.amount)}</strong> · Trạng thái tiếp nhận:{' '}
          <code>{lastPaymentResult.ackStatus}</code>
        </div>
      )}

      {actionError && (
        <div className="alert-error" role="alert">
          {actionError}
        </div>
      )}

      <section className="card" aria-labelledby="my-invoices-heading">
        <div className="section-header">
          <div>
            <h2 id="my-invoices-heading">Hóa đơn EasyBooks của tôi ({invoices.length})</h2>
            <p className="muted-text">
              Thanh toán qua cổng SePay / PayOS để kích hoạt Webhook HMAC gạch nợ tự động.
            </p>
          </div>
          <button
            type="button"
            className="btn-secondary btn-sm"
            onClick={() => void refreshAll()}
            disabled={loading}
          >
            {loading ? 'Đang tải...' : 'Làm mới'}
          </button>
        </div>

        <div className="table-wrapper">
          <table>
            <thead>
              <tr>
                <th>Mã hóa đơn</th>
                <th>Gói EasyBooks</th>
                <th>Đơn vị mua</th>
                <th>Tổng tiền</th>
                <th>Đã thanh toán</th>
                <th>Trạng thái</th>
                <th>Ngày tạo</th>
                <th>Thao tác</th>
              </tr>
            </thead>
            <tbody>
              {invoices.length === 0 ? (
                <tr>
                  <td colSpan={8} className="empty-cell">
                    Bạn chưa có hóa đơn EasyBooks nào. Hãy chọn một gói phía trên để bắt đầu.
                  </td>
                </tr>
              ) : (
                invoices.map((invoice) => {
                  const canPay = invoice.status === 'UNPAID' || invoice.status === 'PARTIAL';
                  const canCancel = invoice.status === 'UNPAID';
                  return (
                    <tr key={invoice.id}>
                      <td>
                        <code>{invoice.invoiceCode}</code>
                      </td>
                      <td>{invoice.servicePackageName || 'Hóa đơn dịch vụ'}</td>
                      <td>{invoice.customerName}</td>
                      <td>{formatCurrency(invoice.totalAmount)}</td>
                      <td>{formatCurrency(invoice.paidAmount)}</td>
                      <td>
                        <StatusBadge status={invoice.status} />
                      </td>
                      <td>{formatDateTime(invoice.createdAt)}</td>
                      <td>
                        <div className="action-group">
                          {canPay && (
                            <button
                              type="button"
                              className="btn-primary btn-sm"
                              disabled={payingInvoiceId === invoice.id}
                              onClick={() => openPaymentModal(invoice)}
                            >
                              {payingInvoiceId === invoice.id ? 'Đang gửi...' : 'Thanh toán'}
                            </button>
                          )}
                          <button
                            type="button"
                            className="btn-secondary btn-sm"
                            onClick={() => void openTransactions(invoice)}
                          >
                            Giao dịch
                          </button>
                          {canCancel && (
                            <button
                              type="button"
                              className="btn-danger-outline btn-sm"
                              disabled={cancellingId === invoice.id}
                              onClick={() => void cancelOrder(invoice.id)}
                            >
                              {cancellingId === invoice.id ? 'Đang hủy...' : 'Hủy'}
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </section>

      {payingTarget && (
        <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Thanh toán hóa đơn EasyBooks">
          <div className="modal-card checkout-pay-modal">
            <div className="section-header">
              <div>
                <h2>Thanh toán hóa đơn: {payingTarget.invoiceCode}</h2>
                <p className="muted-text">
                  {payingTarget.servicePackageName || 'Gói EasyBooks'} · Còn lại:{' '}
                  <strong>
                    {formatCurrency(Math.max(0, payingTarget.totalAmount - payingTarget.paidAmount))}
                  </strong>
                </p>
              </div>
              <button type="button" className="btn-secondary btn-sm" onClick={closePaymentModal}>
                Đóng
              </button>
            </div>

            <form className="form-grid" onSubmit={handleConfirmPayment}>
              <label className="field">
                <span>Cổng thanh toán (Mock Gateway)</span>
                <select
                  value={provider}
                  onChange={(e) => setProvider(e.target.value as PaymentProvider)}
                >
                  <option value="SEPAY">SePay (Chuyển khoản VietQR)</option>
                  <option value="PAYOS">PayOS</option>
                </select>
              </label>

              <label className="field">
                <span>Hình thức thanh toán</span>
                <select
                  value={payMode}
                  onChange={(e) => setPayMode(e.target.value as 'full' | 'partial')}
                >
                  <option value="full">Thanh toán đủ phần còn lại</option>
                  <option value="partial">Thanh toán một phần (demo trạng thái PARTIAL)</option>
                </select>
              </label>

              {payMode === 'partial' && (
                <label className="field">
                  <span>Số tiền thanh toán (VND)</span>
                  <input
                    type="number"
                    min={1}
                    step="1000"
                    value={partialAmount}
                    onChange={(e) => setPartialAmount(e.target.value)}
                    required
                  />
                </label>
              )}

              <div className="action-group">
                <button
                  type="submit"
                  className="btn-primary"
                  disabled={payingInvoiceId === payingTarget.id}
                >
                  {payingInvoiceId === payingTarget.id
                    ? 'Đang ký HMAC & bắn Webhook...'
                    : 'Xác nhận thanh toán'}
                </button>
                <button type="button" className="btn-secondary" onClick={closePaymentModal}>
                  Hủy bỏ
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      <InvoiceTransactionsModal
        invoice={selectedInvoice}
        transactions={transactions}
        loading={txLoading}
        error={txError}
        onClose={closeTransactions}
      />
    </div>
  );
}
