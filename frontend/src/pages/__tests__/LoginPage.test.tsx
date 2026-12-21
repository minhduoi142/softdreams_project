import { describe, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { LoginPage } from '../LoginPage';

describe('LoginPage', () => {
  it('submits entered credentials to onLogin', async () => {
    const onLogin = vi.fn().mockResolvedValue(true);

    render(<LoginPage isSubmitting={false} error={null} onLogin={onLogin} />);

    fireEvent.change(screen.getByLabelText(/username/i), { target: { value: 'admin' } });
    fireEvent.change(screen.getByLabelText(/password/i), { target: { value: 'Admin@123' } });
    fireEvent.click(screen.getByRole('button', { name: /đăng nhập dashboard/i }));

    await waitFor(() => {
      expect(onLogin).toHaveBeenCalledWith({ username: 'admin', password: 'Admin@123' });
    });
  });

  it('switches to register tab, validates confirm password, and calls onRegister', async () => {
    const onRegister = vi.fn().mockResolvedValue(true);

    render(<LoginPage isSubmitting={false} error={null} onLogin={vi.fn()} onRegister={onRegister} />);

    fireEvent.click(screen.getByRole('tab', { name: /đăng ký/i }));

    fireEvent.change(screen.getByLabelText(/tên doanh nghiệp/i), { target: { value: 'Cong ty ABC' } });
    fireEvent.change(screen.getByLabelText(/tên đăng nhập/i), { target: { value: 'ketoan_abc' } });
    fireEvent.change(screen.getByLabelText(/^mật khẩu$/i), { target: { value: 'Secret@123' } });
    fireEvent.change(screen.getByLabelText(/xác nhận mật khẩu/i), { target: { value: 'Secret@123' } });

    fireEvent.click(screen.getByRole('button', { name: /tạo tài khoản easybooks/i }));

    await waitFor(() => {
      expect(onRegister).toHaveBeenCalledWith({
        username: 'ketoan_abc',
        fullName: 'Cong ty ABC',
        password: 'Secret@123',
      });
    });
  });

  it('renders error alert when login fails', () => {
    render(<LoginPage isSubmitting={false} error="Invalid username or password" onLogin={vi.fn()} />);

    expect(screen.getByRole('alert')).toHaveTextContent('Invalid username or password');
  });
});
