import { describe, it, expect, beforeEach, vi } from 'vitest';
import { authService } from '../authService';
import axiosClient, { ACCESS_TOKEN_KEY, AUTH_USER_KEY, REFRESH_TOKEN_KEY } from '../axiosClient';

describe('authService', () => {
  beforeEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('login stores tokens and user profile in localStorage', async () => {
    vi.spyOn(axiosClient, 'post').mockResolvedValue({
      status: 200,
      message: 'Login successful',
      data: {
        accessToken: 'acc-1',
        refreshToken: 'ref-1',
        tokenType: 'Bearer',
        expiresIn: 900,
        refreshExpiresIn: 604800,
        username: 'admin',
        fullName: 'System Administrator',
        role: 'ROLE_ADMIN',
      },
      timestamp: '2026-12-18T10:00:00Z',
      errors: null,
    });

    await authService.login({ username: 'admin', password: 'Admin@123' });

    expect(localStorage.getItem(ACCESS_TOKEN_KEY)).toBe('acc-1');
    expect(localStorage.getItem(REFRESH_TOKEN_KEY)).toBe('ref-1');
    expect(authService.getStoredUser()).toEqual({
      username: 'admin',
      fullName: 'System Administrator',
      role: 'ROLE_ADMIN',
    });
  });

  it('register stores new ROLE_USER tokens and profile in localStorage', async () => {
    vi.spyOn(axiosClient, 'post').mockResolvedValue({
      status: 201,
      message: 'Registration successful',
      data: {
        accessToken: 'acc-user-1',
        refreshToken: 'ref-user-1',
        tokenType: 'Bearer',
        expiresIn: 900,
        refreshExpiresIn: 604800,
        username: 'ketoan01',
        fullName: 'Cong ty ABC',
        role: 'ROLE_USER',
      },
      timestamp: '2026-12-18T10:00:00Z',
      errors: null,
    });

    await authService.register({
      username: 'ketoan01',
      password: 'Password123',
      fullName: 'Cong ty ABC',
    });

    expect(localStorage.getItem(ACCESS_TOKEN_KEY)).toBe('acc-user-1');
    expect(authService.getStoredUser()).toEqual({
      username: 'ketoan01',
      fullName: 'Cong ty ABC',
      role: 'ROLE_USER',
    });
  });

  it('logout clears auth storage even if API call rejects', async () => {
    localStorage.setItem(ACCESS_TOKEN_KEY, 'acc-1');
    localStorage.setItem(REFRESH_TOKEN_KEY, 'ref-1');
    localStorage.setItem(AUTH_USER_KEY, JSON.stringify({ username: 'admin', fullName: null, role: 'ROLE_ADMIN' }));

    vi.spyOn(axiosClient, 'post').mockRejectedValue(new Error('Network error'));

    await expect(authService.logout()).rejects.toThrow('Network error');
    expect(localStorage.getItem(ACCESS_TOKEN_KEY)).toBeNull();
    expect(localStorage.getItem(REFRESH_TOKEN_KEY)).toBeNull();
    expect(localStorage.getItem(AUTH_USER_KEY)).toBeNull();
  });
});
