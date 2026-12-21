import { useCallback, useEffect, useState } from 'react';
import { dashboardService } from '../services/dashboardService';
import type { DashboardSummaryResponse } from '../types/dashboard.types';

const POLLING_INTERVAL_MS = 3000;

export interface UseDashboardSummaryResult {
  summary: DashboardSummaryResponse | null;
  loading: boolean;
  error: string | null;
  refresh: () => Promise<void>;
}

/**
 * Custom hook tải và auto-polling 3s cho các thẻ KPI tổng quan trên Dashboard.
 */
export const useDashboardSummary = (autoRefresh = true): UseDashboardSummaryResult => {
  const [summary, setSummary] = useState<DashboardSummaryResponse | null>(null);
  const [loading, setLoading] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);

  const fetchSummary = useCallback(async (silent = false) => {
    if (!silent) {
      setLoading(true);
    }
    try {
      const data = await dashboardService.getSummary();
      setSummary(data);
      setError(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load dashboard summary');
    } finally {
      if (!silent) {
        setLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    void fetchSummary(false);
  }, [fetchSummary]);

  useEffect(() => {
    if (!autoRefresh) {
      return undefined;
    }
    const timer = window.setInterval(() => {
      void fetchSummary(true);
    }, POLLING_INTERVAL_MS);
    return () => window.clearInterval(timer);
  }, [autoRefresh, fetchSummary]);

  const refresh = useCallback(async () => {
    await fetchSummary(true);
  }, [fetchSummary]);

  return {
    summary,
    loading,
    error,
    refresh,
  };
};
