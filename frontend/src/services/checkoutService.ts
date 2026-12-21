import axiosClient from './axiosClient';
import type {
  CheckoutPayRequest,
  CheckoutPayResponse,
  CreatePackageOrderRequest,
  EasyBooksPackageResponse,
} from '../types/checkout.types';
import type { InvoiceResponse } from '../types/invoice.types';

export const checkoutService = {
  getPackages: async (): Promise<EasyBooksPackageResponse[]> => {
    const response = await axiosClient.get<EasyBooksPackageResponse[]>('/packages');
    return response.data;
  },

  createOrder: async (payload: CreatePackageOrderRequest): Promise<InvoiceResponse> => {
    const response = await axiosClient.post<InvoiceResponse, CreatePackageOrderRequest>(
      '/checkout/orders',
      payload
    );
    return response.data;
  },

  payOrder: async (invoiceId: number, payload: CheckoutPayRequest): Promise<CheckoutPayResponse> => {
    const response = await axiosClient.post<CheckoutPayResponse, CheckoutPayRequest>(
      `/checkout/orders/${invoiceId}/pay`,
      payload
    );
    return response.data;
  },
};
