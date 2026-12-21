import { useCallback, useState } from 'react';
import { invoiceService } from '../services/invoiceService';
import type { InvoiceResponse, PaymentTransactionResponse } from '../types/invoice.types';

export interface UseInvoiceTransactionsResult {
  selectedInvoice: InvoiceResponse | null;
  transactions: PaymentTransactionResponse[];
  loading: boolean;
  error: string | null;
  openTransactions: (invoice: InvoiceResponse) => Promise<void>;
  closeTransactions: () => void;
}

/**
 * Custom hook tải lịch sử gạch nợ (payment_transactions) cho Modal chi tiết hóa đơn.
 */
export const useInvoiceTransactions = (): UseInvoiceTransactionsResult => {
  const [selectedInvoice, setSelectedInvoice] = useState<InvoiceResponse | null>(null);
  const [transactions, setTransactions] = useState<PaymentTransactionResponse[]>([]);
  const [loading, setLoading] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);

  const openTransactions = useCallback(async (invoice: InvoiceResponse): Promise<void> => {
    setSelectedInvoice(invoice);
    setTransactions([]);
    setLoading(true);
    setError(null);
    try {
      const list = await invoiceService.getInvoiceTransactions(invoice.id);
      setTransactions(list);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load payment transactions');
    } finally {
      setLoading(false);
    }
  }, []);

  const closeTransactions = useCallback(() => {
    setSelectedInvoice(null);
    setTransactions([]);
    setError(null);
  }, []);

  return {
    selectedInvoice,
    transactions,
    loading,
    error,
    openTransactions,
    closeTransactions,
  };
};
