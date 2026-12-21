import axios, {
  AxiosError,
  AxiosInstance,
  AxiosRequestConfig,
  AxiosResponse,
  InternalAxiosRequestConfig,
} from 'axios';
import { ApiResponse } from '../types/api.types';
import { LoginResponse } from '../types/auth.types';

export const ACCESS_TOKEN_KEY = 'access_token';
export const REFRESH_TOKEN_KEY = 'refresh_token';
export const AUTH_USER_KEY = 'auth_user';
export const AUTH_UNAUTHORIZED_EVENT = 'auth:unauthorized';

interface RetryableRequestConfig extends InternalAxiosRequestConfig {
  _retry?: boolean;
}

export function clearAuthStorage(): void {
  localStorage.removeItem(ACCESS_TOKEN_KEY);
  localStorage.removeItem(REFRESH_TOKEN_KEY);
  localStorage.removeItem(AUTH_USER_KEY);
}

export class ApiClientError extends Error {
  public readonly status: number;
  public readonly errors: Record<string, string> | null;
  public readonly timestamp: string;

  constructor(
    message: string,
    status: number,
    errors: Record<string, string> | null = null,
    timestamp: string = new Date().toISOString()
  ) {
    super(message);
    this.name = 'ApiClientError';
    this.status = status;
    this.errors = errors;
    this.timestamp = timestamp;
  }
}

/**
 * Chuẩn hóa thông báo lỗi trả về từ Backend (ApiResponse.errors / ApiResponse.message).
 */
const formatErrorMessage = (
  apiError: Partial<ApiResponse<unknown>> | undefined,
  fallback: string
): string => {
  if (!apiError) {
    return fallback;
  }

  if (apiError.errors && Object.keys(apiError.errors).length > 0) {
    const fieldMessages = Object.entries(apiError.errors)
      .map(([field, msg]) => `${field}: ${msg}`)
      .join('; ');
    return apiError.message ? `${apiError.message} (${fieldMessages})` : fieldMessages;
  }

  return apiError.message || fallback;
};

const toApiClientError = (error: AxiosError<ApiResponse<unknown>>): ApiClientError => {
  const status = error.response?.status ?? 500;
  const responseData = error.response?.data;
  const message = formatErrorMessage(
    responseData,
    error.message || 'An unexpected network error occurred'
  );
  const errors = responseData?.errors ?? null;
  const timestamp = responseData?.timestamp ?? new Date().toISOString();
  return new ApiClientError(message, status, errors, timestamp);
};

const isAuthBypassUrl = (url?: string): boolean => {
  if (!url) {
    return false;
  }
  return (
    url.includes('/auth/login') ||
    url.includes('/auth/refresh') ||
    url.includes('/auth/logout')
  );
};

const notifyUnauthorized = (): void => {
  clearAuthStorage();
  if (typeof window !== 'undefined') {
    window.dispatchEvent(new CustomEvent(AUTH_UNAUTHORIZED_EVENT));
  }
};

const axiosInstance: AxiosInstance = axios.create({
  baseURL: import.meta.env.VITE_API_URL || 'http://localhost:8080/api/v1',
  timeout: 15000,
  headers: {
    'Content-Type': 'application/json',
    Accept: 'application/json',
  },
});

let refreshPromise: Promise<string> | null = null;

const performSingleFlightRefresh = (): Promise<string> => {
  if (refreshPromise) {
    return refreshPromise;
  }

  const storedRefreshToken = localStorage.getItem(REFRESH_TOKEN_KEY);
  if (!storedRefreshToken) {
    notifyUnauthorized();
    return Promise.reject(new ApiClientError('Session expired', 401));
  }

  refreshPromise = axiosInstance
    .post<ApiResponse<LoginResponse>, ApiResponse<LoginResponse>>(
      '/auth/refresh',
      { refreshToken: storedRefreshToken },
      { headers: { Authorization: undefined } }
    )
    .then((res) => {
      const payload = res.data;
      if (!payload?.accessToken || !payload?.refreshToken) {
        throw new ApiClientError('Invalid refresh response', 401);
      }
      localStorage.setItem(ACCESS_TOKEN_KEY, payload.accessToken);
      localStorage.setItem(REFRESH_TOKEN_KEY, payload.refreshToken);
      return payload.accessToken;
    })
    .catch((err: unknown) => {
      notifyUnauthorized();
      return Promise.reject(err);
    })
    .finally(() => {
      refreshPromise = null;
    });

  return refreshPromise;
};

// Request Interceptor: tự động đính kèm JWT Bearer token (nếu có và không phải login/refresh)
axiosInstance.interceptors.request.use(
  (config: InternalAxiosRequestConfig): InternalAxiosRequestConfig => {
    if (config.url?.includes('/auth/login') || config.url?.includes('/auth/refresh')) {
      return config;
    }
    const token = localStorage.getItem(ACCESS_TOKEN_KEY);
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  },
  (error: AxiosError): Promise<never> => Promise.reject(error)
);

// Response Interceptor: tự động bóc tách response.data (ApiResponse<T>),
// xoay vòng Refresh Token theo cơ chế Single-Flight khi gặp 401 và chuẩn hóa ApiClientError.
axiosInstance.interceptors.response.use(
  (response: AxiosResponse<ApiResponse<unknown>>): AxiosResponse<ApiResponse<unknown>> =>
    response.data as unknown as AxiosResponse<ApiResponse<unknown>>,
  async (error: AxiosError<ApiResponse<unknown>>): Promise<unknown> => {
    const status = error.response?.status ?? 500;
    const originalRequest = error.config as RetryableRequestConfig | undefined;

    if (
      status === 401 &&
      originalRequest &&
      !originalRequest._retry &&
      !isAuthBypassUrl(originalRequest.url)
    ) {
      originalRequest._retry = true;
      try {
        const newAccessToken = await performSingleFlightRefresh();
        originalRequest.headers = originalRequest.headers ?? {};
        originalRequest.headers.Authorization = `Bearer ${newAccessToken}`;
        return await axiosInstance(originalRequest);
      } catch (refreshError: unknown) {
        if (refreshError instanceof ApiClientError) {
          return Promise.reject(refreshError);
        }
        return Promise.reject(toApiClientError(error));
      }
    }

    return Promise.reject(toApiClientError(error));
  }
);

const axiosClient = {
  get: <T>(url: string, config?: AxiosRequestConfig): Promise<ApiResponse<T>> =>
    axiosInstance.get<ApiResponse<T>, ApiResponse<T>>(url, config),

  post: <T, D = unknown>(
    url: string,
    data?: D,
    config?: AxiosRequestConfig
  ): Promise<ApiResponse<T>> =>
    axiosInstance.post<ApiResponse<T>, ApiResponse<T>, D>(url, data, config),

  put: <T, D = unknown>(
    url: string,
    data?: D,
    config?: AxiosRequestConfig
  ): Promise<ApiResponse<T>> =>
    axiosInstance.put<ApiResponse<T>, ApiResponse<T>, D>(url, data, config),

  patch: <T, D = unknown>(
    url: string,
    data?: D,
    config?: AxiosRequestConfig
  ): Promise<ApiResponse<T>> =>
    axiosInstance.patch<ApiResponse<T>, ApiResponse<T>, D>(url, data, config),

  delete: <T>(url: string, config?: AxiosRequestConfig): Promise<ApiResponse<T>> =>
    axiosInstance.delete<ApiResponse<T>, ApiResponse<T>>(url, config),

  instance: axiosInstance,
};

export default axiosClient;
