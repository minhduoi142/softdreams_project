import axiosClient from './axiosClient';
import type { PageRequestParams, PageResponse } from '../types/api.types';
import type { PaymentProvider, WebhookEventResponse, WebhookEventStatus } from '../types/webhook.types';

export interface GetWebhooksParams extends PageRequestParams {
  status?: WebhookEventStatus;
  provider?: PaymentProvider;
  eventId?: string;
  fromDate?: string;
  toDate?: string;
}

/**
 * Service quản trị Audit Log Webhook (/api/v1/admin/webhooks).
 */
export const webhookAdminService = {
  /** Lấy danh sách webhook_events phân trang (hỗ trợ lọc theo status / provider). */
  getWebhooks: async (params: GetWebhooksParams = {}): Promise<PageResponse<WebhookEventResponse>> => {
    const response = await axiosClient.get<PageResponse<WebhookEventResponse>>('/admin/webhooks', { params });
    return response.data;
  },

  /** Kích hoạt chạy lại thủ công 1 webhook event đang ở trạng thái DEAD_LETTER. */
  replayWebhook: async (id: number): Promise<WebhookEventResponse> => {
    const response = await axiosClient.post<WebhookEventResponse>(`/admin/webhooks/${id}/replay`);
    return response.data;
  },
};
