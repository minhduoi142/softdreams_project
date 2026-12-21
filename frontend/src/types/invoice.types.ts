import type { PaymentProvider } from './webhook.types';

export type InvoiceStatus = 'UNPAID' | 'PARTIAL' | 'PAID' | 'CANCELLED';

export interface CreateInvoiceRequest {
  invoiceCode: string;
  customerName: string;
  totalAmount: number;
}

export interface InvoiceResponse {
  id: number;
  invoiceCode: string;
  customerName: string;
  servicePackageCode?: string | null;
  servicePackageName?: string | null;
  ownerUsername?: string | null;
  totalAmount: number;
  paidAmount: number;
  overpaidAmount: number;
  status: InvoiceStatus;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface PaymentTransactionResponse {
  id: number;
  invoiceId: number;
  webhookEventId: number;
  provider: PaymentProvider;
  externalTxRef: string | null;
  amount: number;
  balanceAfter: number;
  createdAt: string;
}
