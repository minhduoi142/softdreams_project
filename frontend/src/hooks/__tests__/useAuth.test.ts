import { describe, it, expect, beforeEach, vi } from 'vitest';
import { renderHook, act, waitFor } from '@testing-library/react';
import { useAuth } from '../useAuth';
import { authService } from '../../services/authService';
import { ACCESS_TOKEN_KEY, AUTH_UNAUTHORIZED_EVENT } from '../../services/axiosClient';

describe('useAuth', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('restores authenticated session via getMe when token exists', async () => {
    localStorage.setItem(ACCESS_TOKEN_KEY, 'valid-jwt');
    vi.spyOn(authService, 'getMe').mockResolvedValue({
      status: 200,
      message: 'Success',
      data: { username: 'admin', fullName: 'Admin', role: 'ROLE_ADMIN' },
      timestamp: '2026-12-18T10:00:00Z',
      errors: null,
    });

    const { result } = renderHook(() => useAuth());

    await waitFor(() => {
      expect(result.current.isInitializing).toBe(false);
    });
    expect(result.current.isAuthenticated).toBe(true);
    expect(result.current.user?.username).toBe('admin');
  });

  it('clears user state on auth:unauthorized event', async () => {
    localStorage.setItem(ACCESS_TOKEN_KEY, 'valid-jwt');
    vi.spyOn(authService, 'getMe').mockResolvedValue({
      status: 200,
      message: 'Success',
      data: { username: 'admin', fullName: 'Admin', role: 'ROLE_ADMIN' },
      timestamp: '2026-12-18T10:00:00Z',
      errors: null,
    });

    const { result } = renderHook(() => useAuth());
    await waitFor(() => expect(result.current.isAuthenticated).toBe(true));

    act(() => {
      window.dispatchEvent(new CustomEvent(AUTH_UNAUTHORIZED_EVENT));
    });

    expect(result.current.isAuthenticated).toBe(false);
    expect(result.current.error).toContain('hết hạn');
  });
});
