import { useCallback, useEffect, useState } from 'react';
import { invoiceService } from '../services/invoiceService';
import type { CreateInvoiceRequest, InvoiceResponse } from '../types/invoice.types';

const POLLING_INTERVAL_MS = 3000;

export interface UseInvoicesResult {
  invoices: InvoiceResponse[];
  totalElements: number;
  loading: boolean;
  creating: boolean;
  cancellingId: number | null;
  error: string | null;
  createError: string | null;
  cancelError: string | null;
  autoRefresh: boolean;
  setAutoRefresh: (enabled: boolean) => void;
  refresh: () => Promise<void>;
  createInvoice: (payload: CreateInvoiceRequest) => Promise<boolean>;
  cancelInvoice: (id: number) => Promise<boolean>;
}

/**
 * Custom hook quản lý state danh sách Hóa đơn:
 * - Tự động tải lần đầu và polling mỗi 3s khi bật autoRefresh.
 * - Tách riêng `error` (lỗi polling), `createError` (lỗi tạo), và `cancelError` (lỗi hủy) để polling không làm mất thông báo lỗi thao tác.
 */
export const useInvoices = (): UseInvoicesResult => {
  const [invoices, setInvoices] = useState<InvoiceResponse[]>([]);
  const [totalElements, setTotalElements] = useState<number>(0);
  const [loading, setLoading] = useState<boolean>(false);
  const [creating, setCreating] = useState<boolean>(false);
  const [cancellingId, setCancellingId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [createError, setCreateError] = useState<string | null>(null);
  const [cancelError, setCancelError] = useState<string | null>(null);
  const [autoRefresh, setAutoRefresh] = useState<boolean>(true);

  const fetchInvoices = useCallback(async (silent = false) => {
    if (!silent) {
      setLoading(true);
    }
    try {
      const page = await invoiceService.getInvoices({
        page: 0,
        size: 20,
        sortBy: 'createdAt',
        sortDir: 'desc',
      });
      setInvoices(page.content);
      setTotalElements(page.totalElements);
      setError(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load invoices');
    } finally {
      if (!silent) {
        setLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    void fetchInvoices(false);
  }, [fetchInvoices]);

  useEffect(() => {
    if (!autoRefresh) {
      return undefined;
    }
    const timer = window.setInterval(() => {
      void fetchInvoices(true);
    }, POLLING_INTERVAL_MS);
    return () => window.clearInterval(timer);
  }, [autoRefresh, fetchInvoices]);

  const createInvoice = useCallback(
    async (payload: CreateInvoiceRequest): Promise<boolean> => {
      setCreating(true);
      setCreateError(null);
      try {
        await invoiceService.createInvoice(payload);
        await fetchInvoices(true);
        return true;
      } catch (err) {
        setCreateError(err instanceof Error ? err.message : 'Failed to create invoice');
        return false;
      } finally {
        setCreating(false);
      }
    },
    [fetchInvoices]
  );

  const cancelInvoice = useCallback(
    async (id: number): Promise<boolean> => {
      setCancellingId(id);
      setCancelError(null);
      try {
        await invoiceService.cancelInvoice(id);
        await fetchInvoices(true);
        return true;
      } catch (err) {
        setCancelError(err instanceof Error ? err.message : 'Failed to cancel invoice');
        return false;
      } finally {
        setCancellingId(null);
      }
    },
    [fetchInvoices]
  );

  const refresh = useCallback(async () => {
    await fetchInvoices(false);
  }, [fetchInvoices]);

  return {
    invoices,
    totalElements,
    loading,
    creating,
    cancellingId,
    error,
    createError,
    cancelError,
    autoRefresh,
    setAutoRefresh,
    refresh,
    createInvoice,
    cancelInvoice,
  };
};
