import type { DashboardSummaryResponse } from '../../types/dashboard.types';
import { formatCurrency } from '../../utils/formatters';

interface DashboardSummaryCardsProps {
  summary: DashboardSummaryResponse | null;
  loading: boolean;
  error: string | null;
}

export function DashboardSummaryCards({
  summary,
  loading,
  error,
}: DashboardSummaryCardsProps) {
  if (error) {
    return (
      <section className="card">
        <p className="error-text">{error}</p>
      </section>
    );
  }

  return (
    <section className="kpi-grid" aria-label="Dashboard KPI Summary">
      <div className="kpi-card">
        <span className="kpi-label">Tổng Hóa Đơn</span>
        <strong className="kpi-value">
          {loading && !summary ? '...' : (summary?.totalInvoices ?? 0)}
        </strong>
        <span className="kpi-sub">
          PAID: {summary?.paidInvoices ?? 0} · PARTIAL: {summary?.partialInvoices ?? 0} · UNPAID:{' '}
          {summary?.unpaidInvoices ?? 0} · CANCELLED: {summary?.cancelledInvoices ?? 0}
        </span>
      </div>

      <div className="kpi-card">
        <span className="kpi-label">Tổng Tiền Đã Gạch Nợ</span>
        <strong className="kpi-value kpi-success">
          {loading && !summary ? '...' : formatCurrency(summary?.totalCollectedAmount ?? 0)}
        </strong>
        <span className="kpi-sub">
          Trả thừa: {formatCurrency(summary?.totalOverpaidAmount ?? 0)}
        </span>
      </div>

      <div className="kpi-card">
        <span className="kpi-label">Webhook Đã Xử Lý</span>
        <strong className="kpi-value">
          {loading && !summary ? '...' : (summary?.processedWebhooks ?? 0)} /{' '}
          {summary?.totalWebhookEvents ?? 0}
        </strong>
        <span className="kpi-sub">Đang chờ / xử lý: {summary?.pendingWebhooks ?? 0}</span>
      </div>

      <div className="kpi-card">
        <span className="kpi-label">DEAD_LETTER Cần Replay</span>
        <strong
          className={`kpi-value ${(summary?.deadLetterWebhooks ?? 0) > 0 ? 'kpi-danger' : ''}`}
        >
          {loading && !summary ? '...' : (summary?.deadLetterWebhooks ?? 0)}
        </strong>
        <span className="kpi-sub">Kiểm tra &amp; Replay tại bảng Audit Log</span>
      </div>
    </section>
  );
}
