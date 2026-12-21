import type { InvoiceResponse, PaymentTransactionResponse } from '../../types/invoice.types';
import { formatCurrency, formatDateTime } from '../../utils/formatters';
import { StatusBadge } from '../common/StatusBadge';

interface InvoiceTransactionsModalProps {
  invoice: InvoiceResponse | null;
  transactions: PaymentTransactionResponse[];
  loading: boolean;
  error: string | null;
  onClose: () => void;
}

export function InvoiceTransactionsModal({
  invoice,
  transactions,
  loading,
  error,
  onClose,
}: InvoiceTransactionsModalProps) {
  if (!invoice) {
    return null;
  }

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Chi tiết giao dịch hóa đơn">
      <div className="modal-card">
        <div className="section-header">
          <div>
            <h2>Chi tiết Hóa đơn: {invoice.invoiceCode}</h2>
            <p className="muted-text">
              Khách hàng: {invoice.customerName} · Tổng tiền: {formatCurrency(invoice.totalAmount)} · Đã
              trả: {formatCurrency(invoice.paidAmount)} · Trả thừa:{' '}
              {formatCurrency(invoice.overpaidAmount)}
            </p>
          </div>
          <div className="toolbar">
            <StatusBadge status={invoice.status} />
            <button type="button" className="btn btn-secondary" onClick={onClose}>
              Đóng
            </button>
          </div>
        </div>

        {error && <p className="error-text">{error}</p>}

        {loading ? (
          <p className="muted-text">Đang tải lịch sử gạch nợ...</p>
        ) : transactions.length === 0 ? (
          <p className="muted-text">Hóa đơn này chưa có giao dịch gạch nợ nào.</p>
        ) : (
          <div className="table-wrapper">
            <table>
              <thead>
                <tr>
                  <th>TX ID</th>
                  <th>Webhook ID</th>
                  <th>Provider</th>
                  <th>Mã GD Ngân hàng</th>
                  <th>Số tiền</th>
                  <th>Lũy kế sau GD</th>
                  <th>Thời gian</th>
                </tr>
              </thead>
              <tbody>
                {transactions.map((tx) => (
                  <tr key={tx.id}>
                    <td>#{tx.id}</td>
                    <td>#{tx.webhookEventId}</td>
                    <td>{tx.provider}</td>
                    <td className="mono">{tx.externalTxRef ?? '-'}</td>
                    <td>{formatCurrency(tx.amount)}</td>
                    <td>{formatCurrency(tx.balanceAfter)}</td>
                    <td>{formatDateTime(tx.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
