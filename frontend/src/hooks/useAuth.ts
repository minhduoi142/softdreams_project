import { useCallback, useEffect, useState } from 'react';
import { authService } from '../services/authService';
import { AUTH_UNAUTHORIZED_EVENT, ApiClientError, clearAuthStorage } from '../services/axiosClient';
import type { LoginRequest, RegisterRequest, UserProfileResponse } from '../types/auth.types';

export interface UseAuthResult {
  user: UserProfileResponse | null;
  isAuthenticated: boolean;
  isInitializing: boolean;
  isSubmitting: boolean;
  error: string | null;
  clearError: () => void;
  login: (credentials: LoginRequest) => Promise<boolean>;
  register: (payload: RegisterRequest) => Promise<boolean>;
  logout: () => Promise<void>;
  revokeAllSessions: () => Promise<void>;
}

export function useAuth(): UseAuthResult {
  const [user, setUser] = useState<UserProfileResponse | null>(() => authService.getStoredUser());
  const [isInitializing, setIsInitializing] = useState<boolean>(() => authService.hasToken());
  const [isSubmitting, setIsSubmitting] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;

    if (!authService.hasToken()) {
      setUser(null);
      setIsInitializing(false);
      return;
    }

    authService
      .getMe()
      .then((res) => {
        if (active) {
          setUser(res.data);
          setError(null);
        }
      })
      .catch(() => {
        if (active) {
          clearAuthStorage();
          setUser(null);
        }
      })
      .finally(() => {
        if (active) {
          setIsInitializing(false);
        }
      });

    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    const handleUnauthorized = () => {
      setUser(null);
      setError('Phiên đăng nhập đã hết hạn hoặc bị thu hồi. Vui lòng đăng nhập lại.');
    };

    window.addEventListener(AUTH_UNAUTHORIZED_EVENT, handleUnauthorized);
    return () => {
      window.removeEventListener(AUTH_UNAUTHORIZED_EVENT, handleUnauthorized);
    };
  }, []);

  const clearError = useCallback(() => {
    setError(null);
  }, []);

  const login = useCallback(async (credentials: LoginRequest): Promise<boolean> => {
    setIsSubmitting(true);
    setError(null);
    try {
      const response = await authService.login(credentials);
      setUser({
        username: response.data.username,
        fullName: response.data.fullName,
        role: response.data.role,
      });
      return true;
    } catch (err: unknown) {
      const message =
        err instanceof ApiClientError
          ? err.message
          : 'Không thể đăng nhập. Vui lòng kiểm tra thông tin tài khoản.';
      setError(message);
      return false;
    } finally {
      setIsSubmitting(false);
    }
  }, []);

  const register = useCallback(async (payload: RegisterRequest): Promise<boolean> => {
    setIsSubmitting(true);
    setError(null);
    try {
      const response = await authService.register(payload);
      setUser({
        username: response.data.username,
        fullName: response.data.fullName,
        role: response.data.role,
      });
      return true;
    } catch (err: unknown) {
      const message =
        err instanceof ApiClientError
          ? err.message
          : 'Không thể đăng ký tài khoản. Vui lòng thử lại.';
      setError(message);
      return false;
    } finally {
      setIsSubmitting(false);
    }
  }, []);

  const logout = useCallback(async (): Promise<void> => {
    setIsSubmitting(true);
    try {
      await authService.logout();
    } finally {
      setUser(null);
      setError(null);
      setIsSubmitting(false);
    }
  }, []);

  const revokeAllSessions = useCallback(async (): Promise<void> => {
    setIsSubmitting(true);
    try {
      await authService.revokeAll();
    } finally {
      setUser(null);
      setError(null);
      setIsSubmitting(false);
    }
  }, []);

  return {
    user,
    isAuthenticated: Boolean(user),
    isInitializing,
    isSubmitting,
    error,
    clearError,
    login,
    register,
    logout,
    revokeAllSessions,
  };
}
