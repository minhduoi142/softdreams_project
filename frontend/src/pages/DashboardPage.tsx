import { DashboardSummaryCards } from '../components/dashboard/DashboardSummaryCards';
import { InvoiceCreateForm } from '../components/dashboard/InvoiceCreateForm';
import { InvoiceTable } from '../components/dashboard/InvoiceTable';
import { InvoiceTransactionsModal } from '../components/dashboard/InvoiceTransactionsModal';
import { WebhookAuditTable } from '../components/dashboard/WebhookAuditTable';
import { WebhookSimulatorPanel } from '../components/dashboard/WebhookSimulatorPanel';
import { useDashboardSummary } from '../hooks/useDashboardSummary';
import { useInvoices } from '../hooks/useInvoices';
import { useInvoiceTransactions } from '../hooks/useInvoiceTransactions';
import { useWebhookAudit } from '../hooks/useWebhookAudit';
import { useWebhookSimulator } from '../hooks/useWebhookSimulator';
import type { UserProfileResponse } from '../types/auth.types';

interface DashboardPageProps {
  user?: UserProfileResponse | null;
  authSubmitting?: boolean;
  onLogout?: () => Promise<void> | void;
  onRevokeAll?: () => Promise<void> | void;
}

/**
 * Màn hình Dashboard vận hành chính gồm 4 khu vực:
 * 1) KPI Summary Cards (tổng hóa đơn, tiền đã thu, webhook processed/dead-letter).
 * 2) Tạo Hóa đơn mẫu + Giả lập ký/bắn Webhook (kể cả bắn trùng / sai chữ ký).
 * 3) Bảng theo dõi Hóa đơn (xem chi tiết payment_transactions & hủy hóa đơn UNPAID).
 * 4) Bảng Audit Log Webhook + tìm kiếm động + nút Replay DEAD_LETTER.
 */
export function DashboardPage({
  user,
  authSubmitting = false,
  onLogout,
  onRevokeAll,
}: DashboardPageProps = {}) {
  const {
    summary,
    loading: summaryLoading,
    error: summaryError,
    refresh: refreshSummary,
  } = useDashboardSummary();

  const {
    invoices,
    totalElements: invoiceTotal,
    loading: invoicesLoading,
    creating,
    cancellingId,
    error: invoiceError,
    createError: invoiceCreateError,
    cancelError: invoiceCancelError,
    autoRefresh: invoiceAutoRefresh,
    setAutoRefresh: setInvoiceAutoRefresh,
    refresh: refreshInvoices,
    createInvoice,
    cancelInvoice,
  } = useInvoices();

  const {
    selectedInvoice,
    transactions,
    loading: txLoading,
    error: txError,
    openTransactions,
    closeTransactions,
  } = useInvoiceTransactions();

  const {
    events,
    totalElements: webhookTotal,
    statusFilter,
    providerFilter,
    eventIdFilter,
    fromDateFilter,
    toDateFilter,
    setStatusFilter,
    setProviderFilter,
    applySearchFilters,
    resetFilters,
    loading: webhooksLoading,
    replayingId,
    error: webhookError,
    actionError: webhookActionError,
    autoRefresh: webhookAutoRefresh,
    setAutoRefresh: setWebhookAutoRefresh,
    refresh: refreshWebhooks,
    replayEvent,
  } = useWebhookAudit();

  const { sending, result, error: simulatorError, sendSimulation } = useWebhookSimulator();

  const handleCreateInvoice = async (payload: Parameters<typeof createInvoice>[0]) => {
    const ok = await createInvoice(payload);
    if (ok) {
      await refreshSummary();
    }
    return ok;
  };

  const handleCancelInvoice = async (id: number) => {
    const ok = await cancelInvoice(id);
    if (ok) {
      await refreshSummary();
    }
    return ok;
  };

  const handleSimulatedSend = async (payload: Parameters<typeof sendSimulation>[0]) => {
    await sendSimulation(payload);
    await Promise.all([refreshWebhooks(), refreshInvoices(), refreshSummary()]);
  };

  const handleReplay = async (id: number) => {
    await replayEvent(id);
    await refreshSummary();
  };

  return (
    <div className="dashboard-container">
      <header className="dashboard-header">
        <div>
          <h1>Idempotent Payment &amp; Invoice Webhook Engine</h1>
          <p className="muted-text">
            Dashboard vận hành: Tạo/hủy hóa đơn, xem sổ cái payment_transactions, giả lập ký HMAC &amp; Replay DEAD_LETTER
          </p>
        </div>
        {user && (
          <div className="dashboard-user-bar">
            <span className="user-pill">
              {user.username} ({user.role})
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
            {onLogout && (
              <button
                type="button"
                className="btn-danger-outline btn-sm"
                onClick={onLogout}
                disabled={authSubmitting}
              >
                Đăng xuất
              </button>
            )}
          </div>
        )}
      </header>

      <DashboardSummaryCards
        summary={summary}
        loading={summaryLoading}
        error={summaryError}
      />

      <div className="top-grid">
        <InvoiceCreateForm
          creating={creating}
          submitError={invoiceCreateError}
          onCreate={handleCreateInvoice}
        />
        <WebhookSimulatorPanel
          sending={sending}
          result={result}
          error={simulatorError}
          onSend={handleSimulatedSend}
        />
      </div>

      <InvoiceTable
        invoices={invoices}
        totalElements={invoiceTotal}
        loading={invoicesLoading}
        cancellingId={cancellingId}
        error={invoiceError}
        cancelError={invoiceCancelError}
        autoRefresh={invoiceAutoRefresh}
        onToggleAutoRefresh={setInvoiceAutoRefresh}
        onRefresh={refreshInvoices}
        onViewTransactions={openTransactions}
        onCancelInvoice={handleCancelInvoice}
      />

      <WebhookAuditTable
        events={events}
        totalElements={webhookTotal}
        statusFilter={statusFilter}
        providerFilter={providerFilter}
        eventIdFilter={eventIdFilter}
        fromDateFilter={fromDateFilter}
        toDateFilter={toDateFilter}
        loading={webhooksLoading}
        replayingId={replayingId}
        error={webhookError}
        actionError={webhookActionError}
        autoRefresh={webhookAutoRefresh}
        onStatusFilterChange={setStatusFilter}
        onProviderFilterChange={setProviderFilter}
        onApplySearch={applySearchFilters}
        onResetFilters={resetFilters}
        onToggleAutoRefresh={setWebhookAutoRefresh}
        onRefresh={refreshWebhooks}
        onReplay={handleReplay}
      />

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
