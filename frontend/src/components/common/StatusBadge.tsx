import type { InvoiceStatus } from '../../types/invoice.types';
import type { WebhookEventStatus } from '../../types/webhook.types';

export type BadgeStatus = InvoiceStatus | WebhookEventStatus;

interface StatusBadgeProps {
  status: BadgeStatus;
}

const STATUS_STYLE_MAP: Record<BadgeStatus, string> = {
  UNPAID: 'badge badge-neutral',
  PARTIAL: 'badge badge-warning',
  PAID: 'badge badge-success',
  CANCELLED: 'badge badge-muted',
  PENDING: 'badge badge-info',
  PROCESSING: 'badge badge-warning',
  PROCESSED: 'badge badge-success',
  DEAD_LETTER: 'badge badge-danger',
};

export function StatusBadge({ status }: StatusBadgeProps) {
  return <span className={STATUS_STYLE_MAP[status]}>{status}</span>;
}
