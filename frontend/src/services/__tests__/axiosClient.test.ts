import { describe, it, expect, beforeEach, vi } from 'vitest';
import type { AxiosAdapter, InternalAxiosRequestConfig } from 'axios';
import axiosClient, {
  ACCESS_TOKEN_KEY,
  AUTH_UNAUTHORIZED_EVENT,
  ApiClientError,
  REFRESH_TOKEN_KEY,
} from '../axiosClient';
import type { ApiResponse } from '../../types/api.types';
import type { LoginResponse } from '../../types/auth.types';

describe('axiosClient', () => {
  beforeEach(() => {
    localStorage.clear();
    axiosClient.instance.defaults.adapter = undefined;
  });

  it('attaches Bearer token from localStorage and unwraps ApiResponse payload', async () => {
    localStorage.setItem(ACCESS_TOKEN_KEY, 'test-jwt-token');

    let capturedAuthHeader: string | undefined;
    const mockAdapter: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
      capturedAuthHeader = config.headers.Authorization as string | undefined;
      const body: ApiResponse<{ ok: boolean }> = {
        status: 200,
        message: 'Success',
        data: { ok: true },
        timestamp: '2026-12-16T04:37:50.000Z',
        errors: null,
      };
      return {
        data: body,
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      };
    };

    axiosClient.instance.defaults.adapter = mockAdapter;

    const result = await axiosClient.get<{ ok: boolean }>('/sample');

    expect(capturedAuthHeader).toBe('Bearer test-jwt-token');
    expect(result.status).toBe(200);
    expect(result.data).toEqual({ ok: true });
    expect(result.errors).toBeNull();
  });

  it('normalizes validation errors from ApiResponse into ApiClientError', async () => {
    const mockAdapter: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
      const errorBody: ApiResponse<null> = {
        status: 400,
        message: 'Validation failed',
        data: null,
        timestamp: '2026-12-16T04:37:50.000Z',
        errors: { email: 'Email is invalid' },
      };

      const error = Object.assign(new Error('Request failed with status code 400'), {
        isAxiosError: true,
        config,
        response: {
          data: errorBody,
          status: 400,
          statusText: 'Bad Request',
          headers: {},
          config,
        },
      });
      throw error;
    };

    axiosClient.instance.defaults.adapter = mockAdapter;

    await expect(axiosClient.post<null, { email: string }>('/sample', { email: 'bad' })).rejects.toMatchObject({
      name: 'ApiClientError',
      status: 400,
      message: 'Validation failed (email: Email is invalid)',
      errors: { email: 'Email is invalid' },
    } satisfies Partial<ApiClientError>);
  });

  it('performs single-flight refresh on concurrent 401 responses and retries all requests', async () => {
    localStorage.setItem(ACCESS_TOKEN_KEY, 'expired-access');
    localStorage.setItem(REFRESH_TOKEN_KEY, 'valid-refresh-1');

    let refreshCallCount = 0;
    const mockAdapter: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
      if (config.url?.includes('/auth/refresh')) {
        refreshCallCount += 1;
        await new Promise((resolve) => setTimeout(resolve, 15));
        const body: ApiResponse<LoginResponse> = {
          status: 200,
          message: 'Token refreshed',
          data: {
            accessToken: 'fresh-access-2',
            refreshToken: 'fresh-refresh-2',
            tokenType: 'Bearer',
            expiresIn: 900,
            refreshExpiresIn: 604800,
            username: 'admin',
            fullName: 'Admin',
            role: 'ROLE_ADMIN',
          },
          timestamp: '2026-12-18T10:00:00.000Z',
          errors: null,
        };
        return { data: body, status: 200, statusText: 'OK', headers: {}, config };
      }

      if (config.headers.Authorization === 'Bearer fresh-access-2') {
        const body: ApiResponse<{ endpoint: string }> = {
          status: 200,
          message: 'Success',
          data: { endpoint: config.url || '' },
          timestamp: '2026-12-18T10:00:01.000Z',
          errors: null,
        };
        return { data: body, status: 200, statusText: 'OK', headers: {}, config };
      }

      throw Object.assign(new Error('Unauthorized'), {
        isAxiosError: true,
        config,
        response: {
          status: 401,
          statusText: 'Unauthorized',
          headers: {},
          config,
          data: {
            status: 401,
            message: 'Token expired',
            data: null,
            timestamp: '2026-12-18T10:00:00.000Z',
            errors: null,
          },
        },
      });
    };

    axiosClient.instance.defaults.adapter = mockAdapter;

    const [res1, res2] = await Promise.all([
      axiosClient.get<{ endpoint: string }>('/admin/summary'),
      axiosClient.get<{ endpoint: string }>('/invoices'),
    ]);

    expect(refreshCallCount).toBe(1);
    expect(res1.data.endpoint).toBe('/admin/summary');
    expect(res2.data.endpoint).toBe('/invoices');
    expect(localStorage.getItem(ACCESS_TOKEN_KEY)).toBe('fresh-access-2');
    expect(localStorage.getItem(REFRESH_TOKEN_KEY)).toBe('fresh-refresh-2');
  });

  it('clears storage and dispatches auth:unauthorized when refresh fails', async () => {
    localStorage.setItem(ACCESS_TOKEN_KEY, 'expired-access');
    localStorage.setItem(REFRESH_TOKEN_KEY, 'revoked-refresh');

    const unauthorizedHandler = vi.fn();
    window.addEventListener(AUTH_UNAUTHORIZED_EVENT, unauthorizedHandler);

    const mockAdapter: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
      throw Object.assign(new Error('Unauthorized'), {
        isAxiosError: true,
        config,
        response: {
          status: 401,
          statusText: 'Unauthorized',
          headers: {},
          config,
          data: {
            status: 401,
            message: 'Refresh token reuse detected',
            data: null,
            timestamp: '2026-12-18T10:00:00.000Z',
            errors: null,
          },
        },
      });
    };

    axiosClient.instance.defaults.adapter = mockAdapter;

    try {
      await expect(axiosClient.get('/admin/summary')).rejects.toMatchObject({
        status: 401,
      });
      expect(localStorage.getItem(ACCESS_TOKEN_KEY)).toBeNull();
      expect(localStorage.getItem(REFRESH_TOKEN_KEY)).toBeNull();
      expect(unauthorizedHandler).toHaveBeenCalledTimes(1);
    } finally {
      window.removeEventListener(AUTH_UNAUTHORIZED_EVENT, unauthorizedHandler);
    }
  });
});
