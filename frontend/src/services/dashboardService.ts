import axiosClient from './axiosClient';
import type { DashboardSummaryResponse } from '../types/dashboard.types';

/**
 * Service lấy thống kê KPI tổng hợp cho Dashboard (/api/v1/admin/summary).
 */
export const dashboardService = {
  getSummary: async (): Promise<DashboardSummaryResponse> => {
    const response = await axiosClient.get<DashboardSummaryResponse>('/admin/summary');
    return response.data;
  },
};
