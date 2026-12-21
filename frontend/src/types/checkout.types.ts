import type { PaymentProvider, WebhookAckStatus } from './webhook.types';

export interface EasyBooksPackageResponse {
  code: string;
  name: string;
  billingCycle: string;
  price: number;
  description: string;
}

export interface CreatePackageOrderRequest {
  packageCode: string;
  customerName?: string;
}

export interface CheckoutPayRequest {
  provider: PaymentProvider;
  amount?: number;
}

export interface CheckoutPayResponse {
  invoiceCode: string;
  provider: PaymentProvider;
  eventId: string;
  amount: number;
  transactionRef: string;
  ackStatus: WebhookAckStatus;
  message: string;
}
