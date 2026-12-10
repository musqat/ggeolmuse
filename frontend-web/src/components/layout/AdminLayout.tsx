import { Link, Outlet, useNavigate } from 'react-router-dom';
import { Users, TrendingUp, LogOut, Home, BarChart3 } from 'lucide-react';
import { useAuth } from '../../hooks/useAuth';

export default function AdminLayout() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const handleLogout = () => {
    logout();
    navigate('/login');
  };

  return (
    <div className="min-h-screen bg-elevated">
      <header className="bg-gradient-to-r from-red-600 to-red-700 text-white shadow-lg">
        <div className="container mx-auto px-4">
          <div className="flex items-center justify-between h-16">
            <h1 className="text-2xl font-bold">GGeolmuse Admin</h1>

            <div className="flex items-center gap-6">
              <span className="text-sm">
                <span className="opacity-75">관리자:</span>{' '}
                <span className="font-semibold">{user?.nickname ?? user?.email}</span>
              </span>
              <button
                onClick={() => navigate('/')}
                className="flex items-center gap-2 px-4 py-2 bg-surface/10 hover:bg-surface/20 rounded-lg transition"
              >
                <Home className="w-4 h-4" />
                사용자 페이지
              </button>
              <button
                onClick={handleLogout}
                className="flex items-center gap-2 px-4 py-2 bg-surface/10 hover:bg-surface/20 rounded-lg transition"
              >
                <LogOut className="w-4 h-4" />
                로그아웃
              </button>
            </div>
          </div>
        </div>
      </header>

      <nav className="bg-surface border-b border-line shadow-sm">
        <div className="container mx-auto px-4">
          <div className="flex gap-1">
            <Link
              to="/admin/market"
              className="flex items-center gap-2 px-6 py-4 text-tx-1 hover:text-danger hover:bg-danger/10 border-b-2 border-transparent hover:border-danger transition"
            >
              <TrendingUp className="w-5 h-5" />
              <span className="font-medium">시장 데이터 관리</span>
            </Link>
            <Link
              to="/admin/users"
              className="flex items-center gap-2 px-6 py-4 text-tx-1 hover:text-danger hover:bg-danger/10 border-b-2 border-transparent hover:border-danger transition"
            >
              <Users className="w-5 h-5" />
              <span className="font-medium">사용자 관리</span>
            </Link>
            <Link
              to="/admin/stats"
              className="flex items-center gap-2 px-6 py-4 text-tx-1 hover:text-danger hover:bg-danger/10 border-b-2 border-transparent hover:border-danger transition"
            >
              <BarChart3 className="w-5 h-5" />
              <span className="font-medium">통계</span>
            </Link>
          </div>
        </div>
      </nav>

      <main className="container mx-auto px-4 py-8">
        <Outlet />
      </main>

      <footer className="bg-surface border-t border-line mt-auto">
        <div className="container mx-auto px-4 py-4 text-center text-sm text-tx-2">
          <p>© 2025 GGeolmuse Admin Panel. All rights reserved.</p>
        </div>
      </footer>
    </div>
  );
}
