import type { PaymentProvider, WebhookAckStatus } from './webhook.types';

export interface SimulatorSendRequest {
  provider: PaymentProvider;
  eventId: string;
  invoiceCode: string;
  amount: number;
  transactionRef?: string;
  invalidSignature: boolean;
  expiredTimestamp: boolean;
  sendCount: number;
}

export interface SimulatorAttemptResult {
  attemptNumber: number;
  httpStatus: number;
  message: string;
  ackStatus: WebhookAckStatus | null;
  duplicate: boolean;
}

export interface SimulatorSendResponse {
  provider: PaymentProvider;
  eventId: string;
  generatedTimestamp: string;
  generatedSignature: string;
  attempts: SimulatorAttemptResult[];
}
