import { useCallback, useEffect, useState } from 'react';
import { webhookAdminService } from '../services/webhookAdminService';
import type { PaymentProvider, WebhookEventResponse, WebhookEventStatus } from '../types/webhook.types';
import { toUtcIsoString } from '../utils/formatters';

const POLLING_INTERVAL_MS = 3000;

export type WebhookStatusFilter = 'ALL' | WebhookEventStatus;
export type WebhookProviderFilter = 'ALL' | PaymentProvider;

export interface WebhookSearchFilters {
  eventId: string;
  fromDate: string;
  toDate: string;
}

export interface UseWebhookAuditResult {
  events: WebhookEventResponse[];
  totalElements: number;
  statusFilter: WebhookStatusFilter;
  providerFilter: WebhookProviderFilter;
  eventIdFilter: string;
  fromDateFilter: string;
  toDateFilter: string;
  setStatusFilter: (status: WebhookStatusFilter) => void;
  setProviderFilter: (provider: WebhookProviderFilter) => void;
  applySearchFilters: (filters: WebhookSearchFilters) => void;
  resetFilters: () => void;
  loading: boolean;
  replayingId: number | null;
  error: string | null;
  actionError: string | null;
  autoRefresh: boolean;
  setAutoRefresh: (enabled: boolean) => void;
  refresh: () => Promise<void>;
  replayEvent: (id: number) => Promise<void>;
}

/**
 * Custom hook quản lý Audit Log Webhook:
 * - Đồng bộ đầy đủ bộ lọc động (status, provider, eventId, fromDate, toDate) với GET /api/v1/admin/webhooks.
 * - Polling mỗi 3s khi bật autoRefresh; tách riêng `actionError` (lỗi Replay) khỏi `error` (lỗi polling).
 */
export const useWebhookAudit = (): UseWebhookAuditResult => {
  const [events, setEvents] = useState<WebhookEventResponse[]>([]);
  const [totalElements, setTotalElements] = useState<number>(0);
  const [statusFilter, setStatusFilter] = useState<WebhookStatusFilter>('ALL');
  const [providerFilter, setProviderFilter] = useState<WebhookProviderFilter>('ALL');
  const [eventIdFilter, setEventIdFilter] = useState<string>('');
  const [fromDateFilter, setFromDateFilter] = useState<string>('');
  const [toDateFilter, setToDateFilter] = useState<string>('');
  const [loading, setLoading] = useState<boolean>(false);
  const [replayingId, setReplayingId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [autoRefresh, setAutoRefresh] = useState<boolean>(true);

  const fetchWebhooks = useCallback(
    async (silent = false) => {
      if (!silent) {
        setLoading(true);
      }
      try {
        const trimmedEventId = eventIdFilter.trim();
        const page = await webhookAdminService.getWebhooks({
          page: 0,
          size: 20,
          sortBy: 'createdAt',
          sortDir: 'desc',
          status: statusFilter === 'ALL' ? undefined : statusFilter,
          provider: providerFilter === 'ALL' ? undefined : providerFilter,
          eventId: trimmedEventId ? trimmedEventId : undefined,
          fromDate: toUtcIsoString(fromDateFilter),
          toDate: toUtcIsoString(toDateFilter),
        });
        setEvents(page.content);
        setTotalElements(page.totalElements);
        setError(null);
      } catch (err) {
        setError(err instanceof Error ? err.message : 'Failed to load webhook audit log');
      } finally {
        if (!silent) {
          setLoading(false);
        }
      }
    },
    [statusFilter, providerFilter, eventIdFilter, fromDateFilter, toDateFilter]
  );

  useEffect(() => {
    void fetchWebhooks(false);
  }, [fetchWebhooks]);

  useEffect(() => {
    if (!autoRefresh) {
      return undefined;
    }
    const timer = window.setInterval(() => {
      void fetchWebhooks(true);
    }, POLLING_INTERVAL_MS);
    return () => window.clearInterval(timer);
  }, [autoRefresh, fetchWebhooks]);

  const applySearchFilters = useCallback((filters: WebhookSearchFilters) => {
    setEventIdFilter(filters.eventId.trim());
    setFromDateFilter(filters.fromDate);
    setToDateFilter(filters.toDate);
  }, []);

  const resetFilters = useCallback(() => {
    setStatusFilter('ALL');
    setProviderFilter('ALL');
    setEventIdFilter('');
    setFromDateFilter('');
    setToDateFilter('');
  }, []);

  const replayEvent = useCallback(
    async (id: number): Promise<void> => {
      setReplayingId(id);
      setActionError(null);
      try {
        await webhookAdminService.replayWebhook(id);
        await fetchWebhooks(true);
      } catch (err) {
        setActionError(err instanceof Error ? err.message : 'Failed to replay webhook event');
      } finally {
        setReplayingId(null);
      }
    },
    [fetchWebhooks]
  );

  const refresh = useCallback(async () => {
    await fetchWebhooks(false);
  }, [fetchWebhooks]);

  return {
    events,
    totalElements,
    statusFilter,
    providerFilter,
    eventIdFilter,
    fromDateFilter,
    toDateFilter,
    setStatusFilter,
    setProviderFilter,
    applySearchFilters,
    resetFilters,
    loading,
    replayingId,
    error,
    actionError,
    autoRefresh,
    setAutoRefresh,
    refresh,
    replayEvent,
  };
};
