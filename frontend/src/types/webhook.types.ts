export type PaymentProvider = 'SEPAY' | 'PAYOS';

export type WebhookEventStatus = 'PENDING' | 'PROCESSING' | 'PROCESSED' | 'DEAD_LETTER';

export type WebhookAckStatus = 'ACCEPTED' | 'DUPLICATE_IGNORED';

export interface WebhookAckResponse {
  webhookEventId: number | null;
  provider: PaymentProvider;
  eventId: string;
  ackStatus: WebhookAckStatus;
  duplicate: boolean;
}

export interface WebhookEventResponse {
  id: number;
  provider: PaymentProvider;
  eventId: string;
  rawPayload: string;
  status: WebhookEventStatus;
  retryCount: number;
  errorMessage: string | null;
  jobId: string | null;
  processedAt: string | null;
  createdAt: string;
  updatedAt: string;
}
