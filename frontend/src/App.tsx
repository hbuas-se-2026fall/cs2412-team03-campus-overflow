import { useEffect, useState } from 'react';
import {
  BrowserRouter,
  Link,
  Navigate,
  Route,
  Routes,
  useNavigate,
} from 'react-router-dom';
import { AuthProvider, useAuth } from './auth';
import { api } from './api';
import { QuestionListPage } from './pages/QuestionListPage';
import { QuestionDetailPage } from './pages/QuestionDetailPage';
import { AskPage } from './pages/AskPage';
import { LoginPage } from './pages/LoginPage';
import { LeaderboardPage } from './pages/LeaderboardPage';
import { NotificationsPage } from './pages/NotificationsPage';
import CoursePage from './pages/CoursePage';
// 引入新建的两个后台页面
import AdminUsersPage from './pages/AdminUsersPage';
import TeacherCoursesPage from './pages/TeacherCoursesPage';

function Header() {
  const { me, logout } = useAuth();
  const navigate = useNavigate();
  const [unread, setUnread] = useState(0);

  useEffect(() => {
    if (!me) return;
    const load = () =>
      api
        .unreadCount()
        .then((r) => setUnread(r.count))
        .catch(() => undefined);
    load();
    const timer = setInterval(load, 30_000);
    return () => clearInterval(timer);
  }, [me]);

  return (
    <header className="topbar">
      <Link className="brand" to="/">
        CampusOverflow
      </Link>
      <nav>
        <Link to="/">问题</Link>
        <Link to="/courses">课程</Link>
        <Link to="/leaderboard">排行榜</Link>
        {me && (
          <Link to="/notifications">
            通知{unread > 0 && <span className="badge">{unread}</span>}
          </Link>
        )}
        {/* --- 新增：后台入口，根据角色显示 --- */}
        {me?.role === 'ADMIN' && (
          <Link to="/admin/users" style={{ color: 'var(--danger)' }}>
            用户管理
          </Link>
        )}
        {me?.role === 'TEACHER' && (
          <Link to="/teacher/courses" style={{ color: 'var(--accent)' }}>
            课程成员
          </Link>
        )}
      </nav>
      <div className="spacer" />
      {me ? (
        <div className="user">
          <span>{me.displayName}</span>
          <span className="role">{me.role}</span>
          <button onClick={() => logout().then(() => navigate('/'))}>
            退出
          </button>
        </div>
      ) : (
        <Link className="primary" to="/login">
          登录 / 注册
        </Link>
      )}
    </header>
  );
}

function RequireAuth({ children }: { children: JSX.Element }) {
  const { me, loading } = useAuth();
  if (loading) return <p className="muted">加载中…</p>;
  return me ? children : <Navigate to="/login" replace />;
}

// --- 新增：角色守卫组件 ---
function RequireRole({
  children,
  roles,
}: {
  children: JSX.Element;
  roles: string[];
}) {
  const { me, loading } = useAuth();
  if (loading) return <p className="muted">加载中…</p>;
  if (!me) return <Navigate to="/login" replace />;
  if (!roles.includes(me.role)) {
    return (
      <div
        className="form-page"
        style={{ textAlign: 'center', marginTop: '50px' }}
      >
        <h2 style={{ color: 'var(--danger)' }}>403 - 无访问权限</h2>
        <p className="muted">您的角色（{me.role}）无法访问此页面。</p>
        <Link to="/" className="primary">
          返回首页
        </Link>
      </div>
    );
  }
  return children;
}

function AppContent() {
  const { me, loading } = useAuth();

  if (loading) return <p className="muted">加载中…</p>;

  // 未登录：只渲染登录/注册页，其他路径一律重定向到 /login。
  if (!me) {
    return (
      <main>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="*" element={<Navigate to="/login" replace />} />
        </Routes>
      </main>
    );
  }

  return (
    <>
      <Header />
      <main>
        <Routes>
          <Route path="/" element={<QuestionListPage />} />
          <Route path="/courses" element={<CoursePage />} />
          <Route path="/questions/:id" element={<QuestionDetailPage />} />
          <Route
            path="/ask"
            element={
              <RequireAuth>
                <AskPage />
              </RequireAuth>
            }
          />
          <Route path="/login" element={<Navigate to="/" replace />} />
          <Route path="/leaderboard" element={<LeaderboardPage />} />
          <Route
            path="/notifications"
            element={
              <RequireAuth>
                <NotificationsPage />
              </RequireAuth>
            }
          />

          {/* --- 新增：受保护的路由 --- */}
          <Route
            path="/admin/users"
            element={
              <RequireRole roles={['ADMIN']}>
                <AdminUsersPage />
              </RequireRole>
            }
          />
          <Route
            path="/teacher/courses"
            element={
              <RequireRole roles={['TEACHER']}>
                <TeacherCoursesPage />
              </RequireRole>
            }
          />
        </Routes>
      </main>
    </>
  );
}

export function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <AppContent />
      </AuthProvider>
    </BrowserRouter>
  );
}
