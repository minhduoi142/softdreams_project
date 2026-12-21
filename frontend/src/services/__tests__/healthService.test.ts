import { describe, it, expect, vi } from 'vitest';
import axiosClient from '../axiosClient';
import { healthService } from '../healthService';
import type { ApiResponse } from '../../types/api.types';
import type { HealthCheckResponse } from '../../types/health.types';

describe('healthService', () => {
  it('calls GET /health and returns unwrapped HealthCheckResponse', async () => {
    const mockHealth: HealthCheckResponse = {
      service: 'backend',
      status: 'UP',
      version: '1.0.0',
      timestamp: '2026-12-16T04:37:50.123Z',
    };

    const apiResponse: ApiResponse<HealthCheckResponse> = {
      status: 200,
      message: 'Service is healthy',
      data: mockHealth,
      timestamp: '2026-12-16T04:37:50.123Z',
      errors: null,
    };

    const getSpy = vi.spyOn(axiosClient, 'get').mockResolvedValueOnce(apiResponse);

    const result = await healthService.checkHealth();

    expect(getSpy).toHaveBeenCalledWith('/health');
    expect(result).toEqual(mockHealth);
  });
});
