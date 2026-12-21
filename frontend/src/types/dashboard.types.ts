export interface DashboardSummaryResponse {
  totalInvoices: number;
  unpaidInvoices: number;
  partialInvoices: number;
  paidInvoices: number;
  cancelledInvoices: number;
  totalCollectedAmount: number;
  totalOverpaidAmount: number;
  totalWebhookEvents: number;
  processedWebhooks: number;
  deadLetterWebhooks: number;
  pendingWebhooks: number;
}
