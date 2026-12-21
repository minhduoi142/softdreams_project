import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiClientError } from '../services/axiosClient';
import { checkoutService } from '../services/checkoutService';
import { invoiceService } from '../services/invoiceService';
import type {
  CheckoutPayRequest,
  CheckoutPayResponse,
  CreatePackageOrderRequest,
  EasyBooksPackageResponse,
} from '../types/checkout.types';
import type { InvoiceResponse } from '../types/invoice.types';

export interface UseCustomerCheckoutResult {
  packages: EasyBooksPackageResponse[];
  invoices: InvoiceResponse[];
  loading: boolean;
  creatingPackageCode: string | null;
  payingInvoiceId: number | null;
  cancellingId: number | null;
  error: string | null;
  actionError: string | null;
  lastPaymentResult: CheckoutPayResponse | null;
  refreshAll: () => Promise<void>;
  createOrder: (payload: CreatePackageOrderRequest) => Promise<InvoiceResponse | null>;
  payOrder: (invoiceId: number, payload: CheckoutPayRequest) => Promise<CheckoutPayResponse | null>;
  cancelOrder: (invoiceId: number) => Promise<boolean>;
  clearMessages: () => void;
}

export function useCustomerCheckout(): UseCustomerCheckoutResult {
  const [packages, setPackages] = useState<EasyBooksPackageResponse[]>([]);
  const [invoices, setInvoices] = useState<InvoiceResponse[]>([]);
  const [loading, setLoading] = useState<boolean>(true);
  const [creatingPackageCode, setCreatingPackageCode] = useState<string | null>(null);
  const [payingInvoiceId, setPayingInvoiceId] = useState<number | null>(null);
  const [cancellingId, setCancellingId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [lastPaymentResult, setLastPaymentResult] = useState<CheckoutPayResponse | null>(null);
  const pollTimerRef = useRef<number | null>(null);

  const loadData = useCallback(async () => {
    setLoading(true);
    try {
      const [pkgList, invoicePage] = await Promise.all([
        checkoutService.getPackages(),
        invoiceService.getInvoices({ page: 0, size: 50, sortBy: 'createdAt', sortDir: 'desc' }),
      ]);
      setPackages(pkgList);
      setInvoices(invoicePage.content);
      setError(null);
    } catch (err: unknown) {
      const message =
        err instanceof ApiClientError ? err.message : 'Không thể tải dữ liệu gói EasyBooks.';
      setError(message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadData();
    return () => {
      if (pollTimerRef.current !== null) {
        window.clearTimeout(pollTimerRef.current);
      }
    };
  }, [loadData]);

  const clearMessages = useCallback(() => {
    setActionError(null);
    setLastPaymentResult(null);
  }, []);

  const createOrder = useCallback(
    async (payload: CreatePackageOrderRequest): Promise<InvoiceResponse | null> => {
      setCreatingPackageCode(payload.packageCode);
      setActionError(null);
      try {
        const created = await checkoutService.createOrder(payload);
        await loadData();
        return created;
      } catch (err: unknown) {
        const message =
          err instanceof ApiClientError ? err.message : 'Không thể tạo hóa đơn gói dịch vụ.';
        setActionError(message);
        return null;
      } finally {
        setCreatingPackageCode(null);
      }
    },
    [loadData]
  );

  const payOrder = useCallback(
    async (invoiceId: number, payload: CheckoutPayRequest): Promise<CheckoutPayResponse | null> => {
      setPayingInvoiceId(invoiceId);
      setActionError(null);
      try {
        const res = await checkoutService.payOrder(invoiceId, payload);
        setLastPaymentResult(res);
        await loadData();

        // @Async webhook worker có thể cần vài trăm ms để gạch nợ xong -> tự refresh lại lần nữa
        if (pollTimerRef.current !== null) {
          window.clearTimeout(pollTimerRef.current);
        }
        pollTimerRef.current = window.setTimeout(() => {
          void loadData();
        }, 750);

        return res;
      } catch (err: unknown) {
        const message =
          err instanceof ApiClientError ? err.message : 'Thanh toán qua Mock Gateway thất bại.';
        setActionError(message);
        return null;
      } finally {
        setPayingInvoiceId(null);
      }
    },
    [loadData]
  );

  const cancelOrder = useCallback(
    async (invoiceId: number): Promise<boolean> => {
      setCancellingId(invoiceId);
      setActionError(null);
      try {
        await invoiceService.cancelInvoice(invoiceId);
        await loadData();
        return true;
      } catch (err: unknown) {
        const message =
          err instanceof ApiClientError ? err.message : 'Không thể hủy hóa đơn.';
        setActionError(message);
        return false;
      } finally {
        setCancellingId(null);
      }
    },
    [loadData]
  );

  return {
    packages,
    invoices,
    loading,
    creatingPackageCode,
    payingInvoiceId,
    cancellingId,
    error,
    actionError,
    lastPaymentResult,
    refreshAll: loadData,
    createOrder,
    payOrder,
    cancelOrder,
    clearMessages,
  };
}
