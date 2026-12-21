import { FormEvent, useEffect, useState } from 'react';
import type {
  WebhookProviderFilter,
  WebhookSearchFilters,
  WebhookStatusFilter,
} from '../../hooks/useWebhookAudit';
import type { WebhookEventResponse } from '../../types/webhook.types';
import { formatDateTime } from '../../utils/formatters';
import { StatusBadge } from '../common/StatusBadge';

interface WebhookAuditTableProps {
  events: WebhookEventResponse[];
  totalElements: number;
  statusFilter: WebhookStatusFilter;
  providerFilter?: WebhookProviderFilter;
  eventIdFilter?: string;
  fromDateFilter?: string;
  toDateFilter?: string;
  loading: boolean;
  replayingId: number | null;
  error: string | null;
  actionError?: string | null;
  autoRefresh: boolean;
  onStatusFilterChange: (status: WebhookStatusFilter) => void;
  onProviderFilterChange?: (provider: WebhookProviderFilter) => void;
  onApplySearch?: (filters: WebhookSearchFilters) => void;
  onResetFilters?: () => void;
  onToggleAutoRefresh: (enabled: boolean) => void;
  onRefresh: () => Promise<void>;
  onReplay: (id: number) => Promise<void>;
}

const STATUS_OPTIONS: WebhookStatusFilter[] = [
  'ALL',
  'PENDING',
  'PROCESSING',
  'PROCESSED',
  'DEAD_LETTER',
];

const PROVIDER_OPTIONS: WebhookProviderFilter[] = ['ALL', 'SEPAY', 'PAYOS'];

export function WebhookAuditTable({
  events,
  totalElements,
  statusFilter,
  providerFilter = 'ALL',
  eventIdFilter = '',
  fromDateFilter = '',
  toDateFilter = '',
  loading,
  replayingId,
  error,
  actionError = null,
  autoRefresh,
  onStatusFilterChange,
  onProviderFilterChange,
  onApplySearch,
  onResetFilters,
  onToggleAutoRefresh,
  onRefresh,
  onReplay,
}: WebhookAuditTableProps) {
  const [draftEventId, setDraftEventId] = useState<string>(eventIdFilter);
  const [draftFromDate, setDraftFromDate] = useState<string>(fromDateFilter);
  const [draftToDate, setDraftToDate] = useState<string>(toDateFilter);
  const [rangeError, setRangeError] = useState<string | null>(null);

  useEffect(() => {
    setDraftEventId(eventIdFilter);
  }, [eventIdFilter]);

  useEffect(() => {
    setDraftFromDate(fromDateFilter);
  }, [fromDateFilter]);

  useEffect(() => {
    setDraftToDate(toDateFilter);
  }, [toDateFilter]);

  const handleSearchSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (draftFromDate && draftToDate && new Date(draftFromDate) > new Date(draftToDate)) {
      setRangeError('Thời gian bắt đầu (Từ ngày) không được lớn hơn Đến ngày.');
      return;
    }
    setRangeError(null);
    onApplySearch?.({
      eventId: draftEventId,
      fromDate: draftFromDate,
      toDate: draftToDate,
    });
  };

  const handleReset = () => {
    setDraftEventId('');
    setDraftFromDate('');
    setDraftToDate('');
    setRangeError(null);
    onResetFilters?.();
  };

  return (
    <section className="card">
      <div className="section-header">
        <div>
          <h2>Audit Log Webhook ({totalElements})</h2>
          <p className="muted-text">
            Tìm kiếm động (status, provider, eventId, thời gian) &amp; Replay DEAD_LETTER
          </p>
        </div>
        <div className="toolbar">
          <select
            aria-label="Lọc trạng thái webhook"
            value={statusFilter}
            onChange={(e) => onStatusFilterChange(e.target.value as WebhookStatusFilter)}
          >
            {STATUS_OPTIONS.map((option) => (
              <option key={option} value={option}>
                {option}
              </option>
            ))}
          </select>

          <select
            aria-label="Lọc cổng thanh toán"
            value={providerFilter}
            onChange={(e) => onProviderFilterChange?.(e.target.value as WebhookProviderFilter)}
          >
            {PROVIDER_OPTIONS.map((option) => (
              <option key={option} value={option}>
                {option}
              </option>
            ))}
          </select>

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

      <form className="filter-bar" onSubmit={handleSearchSubmit}>
        <label className="field filter-field">
          <span>Event ID (khớp chính xác)</span>
          <input
            aria-label="Tìm theo Event ID"
            type="text"
            value={draftEventId}
            onChange={(e) => setDraftEventId(e.target.value)}
            placeholder="vd: evt_20261216_001"
          />
        </label>

        <label className="field filter-field">
          <span>Từ thời gian</span>
          <input
            aria-label="Từ thời gian"
            type="datetime-local"
            value={draftFromDate}
            onChange={(e) => setDraftFromDate(e.target.value)}
          />
        </label>

        <label className="field filter-field">
          <span>Đến thời gian</span>
          <input
            aria-label="Đến thời gian"
            type="datetime-local"
            value={draftToDate}
            onChange={(e) => setDraftToDate(e.target.value)}
          />
        </label>

        <div className="filter-actions">
          <button type="submit" className="btn btn-primary">
            Tìm kiếm
          </button>
          <button type="button" className="btn btn-secondary" onClick={handleReset}>
            Xóa lọc
          </button>
        </div>
      </form>

      {rangeError && <p className="error-text">{rangeError}</p>}
      {error && <p className="error-text">{error}</p>}
      {actionError && <p className="error-text">{actionError}</p>}

      {loading && events.length === 0 ? (
        <p className="muted-text">Đang tải audit log webhook...</p>
      ) : events.length === 0 ? (
        <p className="muted-text">Chưa có webhook event nào khớp bộ lọc.</p>
      ) : (
        <div className="table-wrapper">
          <table>
            <thead>
              <tr>
                <th>ID</th>
                <th>Provider</th>
                <th>Event ID</th>
                <th>Trạng thái</th>
                <th>Retries</th>
                <th>Payload</th>
                <th>Lỗi / Chi tiết</th>
                <th>Thời gian</th>
                <th>Hành động</th>
              </tr>
            </thead>
            <tbody>
              {events.map((evt) => (
                <tr key={evt.id}>
                  <td>#{evt.id}</td>
                  <td>{evt.provider}</td>
                  <td className="mono">{evt.eventId}</td>
                  <td>
                    <StatusBadge status={evt.status} />
                  </td>
                  <td>{evt.retryCount}</td>
                  <td className="mono-small payload-cell" title={evt.rawPayload}>
                    {evt.rawPayload}
                  </td>
                  <td className="error-cell">{evt.errorMessage ?? '-'}</td>
                  <td>{formatDateTime(evt.createdAt)}</td>
                  <td>
                    {evt.status === 'DEAD_LETTER' ? (
                      <button
                        type="button"
                        className="btn btn-danger"
                        disabled={replayingId === evt.id}
                        onClick={() => void onReplay(evt.id)}
                      >
                        {replayingId === evt.id ? 'Đang replay...' : 'Replay'}
                      </button>
                    ) : (
                      <span className="muted-text">-</span>
                    )}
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
