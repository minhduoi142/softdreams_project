import { useAuth } from './hooks/useAuth';
import { CustomerPortalPage } from './pages/CustomerPortalPage';
import { DashboardPage } from './pages/DashboardPage';
import { LoginPage } from './pages/LoginPage';

export function App() {
  const {
    user,
    isAuthenticated,
    isInitializing,
    isSubmitting,
    error,
    clearError,
    login,
    register,
    logout,
    revokeAllSessions,
  } = useAuth();

  if (isInitializing) {
    return (
      <main className="auth-page">
        <div className="card auth-loading">Đang kiểm tra phiên đăng nhập...</div>
      </main>
    );
  }

  if (!isAuthenticated || !user) {
    return (
      <LoginPage
        isSubmitting={isSubmitting}
        error={error}
        onClearError={clearError}
        onLogin={login}
        onRegister={register}
      />
    );
  }

  if (user.role === 'ROLE_USER') {
    return (
      <CustomerPortalPage
        user={user}
        authSubmitting={isSubmitting}
        onLogout={logout}
        onRevokeAll={revokeAllSessions}
      />
    );
  }

  return (
    <DashboardPage
      user={user}
      authSubmitting={isSubmitting}
      onLogout={logout}
      onRevokeAll={revokeAllSessions}
    />
  );
}

export default App;
