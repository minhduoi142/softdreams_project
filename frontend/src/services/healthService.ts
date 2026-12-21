import axiosClient from './axiosClient';
import { HealthCheckResponse } from '../types/health.types';

export const healthService = {
  checkHealth: async (): Promise<HealthCheckResponse> => {
    const response = await axiosClient.get<HealthCheckResponse>('/health');
    return response.data;
  },
};
