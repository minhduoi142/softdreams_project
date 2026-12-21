import axiosClient, {
  ACCESS_TOKEN_KEY,
  AUTH_USER_KEY,
  REFRESH_TOKEN_KEY,
  clearAuthStorage,
} from './axiosClient';
import type { ApiResponse } from '../types/api.types';
import type {
  LoginRequest,
  LoginResponse,
  LogoutRequest,
  RefreshTokenRequest,
  RegisterRequest,
  UserProfileResponse,
} from '../types/auth.types';

const persistSession = (data: LoginResponse): UserProfileResponse => {
  const user: UserProfileResponse = {
    username: data.username,
    fullName: data.fullName,
    role: data.role,
  };
  localStorage.setItem(ACCESS_TOKEN_KEY, data.accessToken);
  localStorage.setItem(REFRESH_TOKEN_KEY, data.refreshToken);
  localStorage.setItem(AUTH_USER_KEY, JSON.stringify(user));
  return user;
};

export const authService = {
  login: async (payload: LoginRequest): Promise<ApiResponse<LoginResponse>> => {
    const response = await axiosClient.post<LoginResponse, LoginRequest>('/auth/login', payload);
    persistSession(response.data);
    return response;
  },

  register: async (payload: RegisterRequest): Promise<ApiResponse<LoginResponse>> => {
    const response = await axiosClient.post<LoginResponse, RegisterRequest>('/auth/register', payload);
    persistSession(response.data);
    return response;
  },

  refresh: async (payload: RefreshTokenRequest): Promise<ApiResponse<LoginResponse>> => {
    const response = await axiosClient.post<LoginResponse, RefreshTokenRequest>('/auth/refresh', payload);
    persistSession(response.data);
    return response;
  },

  logout: async (): Promise<void> => {
    const refreshToken = localStorage.getItem(REFRESH_TOKEN_KEY);
    try {
      const body: LogoutRequest = { refreshToken };
      await axiosClient.post<void, LogoutRequest>('/auth/logout', body);
    } finally {
      clearAuthStorage();
    }
  },

  revokeAll: async (): Promise<void> => {
    try {
      await axiosClient.post<void>('/auth/revoke-all');
    } finally {
      clearAuthStorage();
    }
  },

  getMe: async (): Promise<ApiResponse<UserProfileResponse>> => {
    const response = await axiosClient.get<UserProfileResponse>('/auth/me');
    localStorage.setItem(AUTH_USER_KEY, JSON.stringify(response.data));
    return response;
  },

  getStoredUser: (): UserProfileResponse | null => {
    const raw = localStorage.getItem(AUTH_USER_KEY);
    if (!raw) {
      return null;
    }
    try {
      return JSON.parse(raw) as UserProfileResponse;
    } catch {
      return null;
    }
  },

  hasToken: (): boolean => Boolean(localStorage.getItem(ACCESS_TOKEN_KEY)),
};
