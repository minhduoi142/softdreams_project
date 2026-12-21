import axiosClient from './axiosClient';
import type { PageRequestParams, PageResponse } from '../types/api.types';
import type {
  CreateInvoiceRequest,
  InvoiceResponse,
  InvoiceStatus,
  PaymentTransactionResponse,
} from '../types/invoice.types';

export interface GetInvoicesParams extends PageRequestParams {
  status?: InvoiceStatus;
}

/**
 * Service thuần túy gọi các API Hóa đơn (/api/v1/invoices) thông qua axiosClient.
 */
export const invoiceService = {
  /** Tạo hóa đơn mẫu mới (trả về InvoiceResponse đã bóc tách từ ApiResponse.data). */
  createInvoice: async (payload: CreateInvoiceRequest): Promise<InvoiceResponse> => {
    const response = await axiosClient.post<InvoiceResponse, CreateInvoiceRequest>('/invoices', payload);
    return response.data;
  },

  /** Lấy danh sách hóa đơn phân trang để hiển thị & polling trên Dashboard. */
  getInvoices: async (params: GetInvoicesParams = {}): Promise<PageResponse<InvoiceResponse>> => {
    const response = await axiosClient.get<PageResponse<InvoiceResponse>>('/invoices', { params });
    return response.data;
  },

  /** Lấy lịch sử các đợt gạch nợ (payment_transactions) của 1 hóa đơn. */
  getInvoiceTransactions: async (id: number): Promise<PaymentTransactionResponse[]> => {
    const response = await axiosClient.get<PaymentTransactionResponse[]>(`/invoices/${id}/transactions`);
    return response.data;
  },

  /** Hủy một hóa đơn đang ở trạng thái UNPAID -> CANCELLED. */
  cancelInvoice: async (id: number): Promise<InvoiceResponse> => {
    const response = await axiosClient.patch<InvoiceResponse>(`/invoices/${id}/cancel`);
    return response.data;
  },
};
