import type { InvoiceResponse } from '../../types/invoice.types';
import { formatCurrency, formatDateTime } from '../../utils/formatters';
import { StatusBadge } from '../common/StatusBadge';

interface InvoiceTableProps {
  invoices: InvoiceResponse[];
  totalElements: number;
  loading: boolean;
  cancellingId?: number | null;
  error: string | null;
  cancelError?: string | null;
  autoRefresh: boolean;
  onToggleAutoRefresh: (enabled: boolean) => void;
  onRefresh: () => Promise<void>;
  onViewTransactions?: (invoice: InvoiceResponse) => Promise<void>;
  onCancelInvoice?: (id: number) => Promise<boolean>;
}

export function InvoiceTable({
  invoices,
  totalElements,
  loading,
  cancellingId = null,
  error,
  cancelError = null,
  autoRefresh,
  onToggleAutoRefresh,
  onRefresh,
  onViewTransactions,
  onCancelInvoice,
}: InvoiceTableProps) {
  return (
    <section className="card">
      <div className="section-header">
        <div>
          <h2>Theo dõi Hóa đơn ({totalElements})</h2>
          <p className="muted-text">Tự động cập nhật trạng thái gạch nợ mỗi 3 giây</p>
        </div>
        <div className="toolbar">
          <label className="checkbox-item">
            <input
              type="checkbox"
              checked={autoRefresh}
              onChange={(e) => onToggleAutoRefresh(e.target.checked)}
            />
            <span>Auto-refresh 3s</span>
          </label>
          <button type="button" className="btn btn-secondary" onClick={() => void onRefresh()}>
            Làm mới
          </button>
        </div>
      </div>

      {error && <p className="error-text">{error}</p>}
      {cancelError && <p className="error-text">{cancelError}</p>}

      {loading && invoices.length === 0 ? (
        <p className="muted-text">Đang tải danh sách hóa đơn...</p>
      ) : invoices.length === 0 ? (
        <p className="muted-text">Chưa có hóa đơn nào. Hãy tạo hóa đơn mẫu ở phía trên.</p>
      ) : (
        <div className="table-wrapper">
          <table>
            <thead>
              <tr>
                <th>Mã HĐ</th>
                <th>Khách hàng</th>
                <th>Tổng tiền</th>
                <th>Đã thanh toán</th>
                <th>Trả thừa</th>
                <th>Trạng thái</th>
                <th>Version</th>
                <th>Cập nhật</th>
                <th>Hành động</th>
              </tr>
            </thead>
            <tbody>
              {invoices.map((inv) => (
                <tr key={inv.id}>
                  <td className="mono">{inv.invoiceCode}</td>
                  <td>{inv.customerName}</td>
                  <td>{formatCurrency(inv.totalAmount)}</td>
                  <td>{formatCurrency(inv.paidAmount)}</td>
                  <td>{formatCurrency(inv.overpaidAmount)}</td>
                  <td>
                    <StatusBadge status={inv.status} />
                  </td>
                  <td>v{inv.version}</td>
                  <td>{formatDateTime(inv.updatedAt)}</td>
                  <td>
                    <div className="action-group">
                      <button
                        type="button"
                        className="btn btn-secondary btn-sm"
                        onClick={() => void onViewTransactions?.(inv)}
                      >
                        Chi tiết
                      </button>
                      {inv.status === 'UNPAID' && (
                        <button
                          type="button"
                          className="btn btn-danger"
                          disabled={cancellingId === inv.id}
                          onClick={() => void onCancelInvoice?.(inv.id)}
                        >
                          {cancellingId === inv.id ? 'Đang hủy...' : 'Hủy'}
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
