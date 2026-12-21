import { FormEvent, useState } from 'react';
import type { LoginRequest, RegisterRequest } from '../types/auth.types';

interface LoginPageProps {
  isSubmitting: boolean;
  error: string | null;
  onClearError?: () => void;
  onLogin: (credentials: LoginRequest) => Promise<boolean>;
  onRegister?: (payload: RegisterRequest) => Promise<boolean>;
}

type AuthMode = 'login' | 'register';

export function LoginPage({
  isSubmitting,
  error,
  onClearError,
  onLogin,
  onRegister,
}: LoginPageProps) {
  const [mode, setMode] = useState<AuthMode>('login');
  const [username, setUsername] = useState('admin');
  const [password, setPassword] = useState('');
  const [regUsername, setRegUsername] = useState('');
  const [regFullName, setRegFullName] = useState('');
  const [regPassword, setRegPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [localError, setLocalError] = useState<string | null>(null);

  const switchMode = (nextMode: AuthMode) => {
    setMode(nextMode);
    setLocalError(null);
    onClearError?.();
  };

  const handleLoginSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setLocalError(null);
    if (!username.trim() || !password) {
      return;
    }
    await onLogin({ username: username.trim(), password });
  };

  const handleRegisterSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setLocalError(null);
    if (!onRegister) {
      return;
    }
    if (regPassword !== confirmPassword) {
      setLocalError('Mật khẩu xác nhận không khớp.');
      return;
    }
    await onRegister({
      username: regUsername.trim(),
      fullName: regFullName.trim(),
      password: regPassword,
    });
  };

  const displayedError = localError || error;

  return (
    <main className="auth-page">
      <section className="card auth-card" aria-labelledby="login-heading">
        <div className="auth-header">
          <span className="auth-badge">Softdreams · EasyBooks Billing &amp; Webhook Engine</span>
          <h1 id="login-heading">
            {mode === 'login' ? 'Webhook Engine Operator Login' : 'Đăng ký tài khoản EasyBooks'}
          </h1>
          <p className="muted-text">
            {mode === 'login'
              ? 'Đăng nhập tài khoản Khách hàng (EasyBooks) hoặc Quản trị viên (Dashboard).'
              : 'Tạo tài khoản khách hàng mới để chọn mua gói dịch vụ kế toán EasyBooks và thanh toán.'}
          </p>
        </div>

        <div className="auth-tabs" role="tablist" aria-label="Chế độ xác thực">
          <button
            type="button"
            role="tab"
            aria-selected={mode === 'login'}
            className={mode === 'login' ? 'auth-tab active' : 'auth-tab'}
            onClick={() => switchMode('login')}
            disabled={isSubmitting}
          >
            Đăng nhập
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={mode === 'register'}
            className={mode === 'register' ? 'auth-tab active' : 'auth-tab'}
            onClick={() => switchMode('register')}
            disabled={isSubmitting}
          >
            Đăng ký
          </button>
        </div>

        {mode === 'login' ? (
          <form className="form-grid" onSubmit={handleLoginSubmit}>
            <label className="field">
              <span>Username</span>
              <input
                type="text"
                name="username"
                autoComplete="username"
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                placeholder="admin hoặc user"
                required
                disabled={isSubmitting}
              />
            </label>

            <label className="field">
              <span>Password</span>
              <input
                type="password"
                name="password"
                autoComplete="current-password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="••••••••"
                required
                disabled={isSubmitting}
              />
            </label>

            {displayedError && (
              <div className="alert-error" role="alert">
                {displayedError}
              </div>
            )}

            <button type="submit" className="btn-primary auth-submit" disabled={isSubmitting}>
              {isSubmitting ? 'Đang xác thực...' : 'Đăng nhập Dashboard'}
            </button>
          </form>
        ) : (
          <form className="form-grid" onSubmit={handleRegisterSubmit}>
            <label className="field">
              <span>Tên doanh nghiệp / Họ tên</span>
              <input
                type="text"
                name="fullName"
                value={regFullName}
                onChange={(e) => setRegFullName(e.target.value)}
                placeholder="Công ty TNHH ABC"
                required
                minLength={2}
                disabled={isSubmitting}
              />
            </label>

            <label className="field">
              <span>Tên đăng nhập</span>
              <input
                type="text"
                name="regUsername"
                autoComplete="username"
                value={regUsername}
                onChange={(e) => setRegUsername(e.target.value)}
                placeholder="ketoan_abc"
                required
                minLength={3}
                disabled={isSubmitting}
              />
            </label>

            <label className="field">
              <span>Mật khẩu</span>
              <input
                type="password"
                name="regPassword"
                autoComplete="new-password"
                value={regPassword}
                onChange={(e) => setRegPassword(e.target.value)}
                placeholder="Tối thiểu 6 ký tự"
                required
                minLength={6}
                disabled={isSubmitting}
              />
            </label>

            <label className="field">
              <span>Xác nhận mật khẩu</span>
              <input
                type="password"
                name="confirmPassword"
                autoComplete="new-password"
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                placeholder="Nhập lại mật khẩu"
                required
                minLength={6}
                disabled={isSubmitting}
              />
            </label>

            {displayedError && (
              <div className="alert-error" role="alert">
                {displayedError}
              </div>
            )}

            <button type="submit" className="btn-primary auth-submit" disabled={isSubmitting}>
              {isSubmitting ? 'Đang tạo tài khoản...' : 'Tạo tài khoản EasyBooks'}
            </button>
          </form>
        )}

        <div className="auth-hint muted-text">
          <div>
            Admin: <code>admin</code> / <code>Admin@123</code>
          </div>
          <div>
            Khách hàng: <code>user</code> / <code>User@123</code>
          </div>
        </div>
      </section>
    </main>
  );
}
