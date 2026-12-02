import { Suspense, lazy } from 'react';
import { Navigate, Route, Routes, useLocation, useParams } from 'react-router-dom';
import { Spin } from 'antd';
import { AppLayoutShell } from './layouts/AppLayoutShell';
import { NewsCenterPage } from './pages/news/NewsCenterPage';
import { AnalysisPage } from './pages/analysis/AnalysisPage';
import { InsightsListPage } from './pages/analysis/InsightsListPage';
import { InsightDetailPage } from './pages/analysis/InsightDetailPage';
import { AnalysisDailyBriefPage } from './pages/analysis/AnalysisDailyBriefPage';
import { LoginPage } from './pages/auth/LoginPage';
import { SsoLandingPage } from './pages/auth/SsoLandingPage';
import { ProfilePage } from './pages/profile/ProfilePage';
import { SupplyChainPage } from './pages/supplychain/SupplyChainPage';
import { EmptyState } from './components/EmptyState';
import { AdminRoute } from './components/AdminRoute';
import { useAuth } from './auth/AuthContext';

/** 管理后台独立 chunk：普通用户不加载 admin 代码（指南第八节） */
const AdminApp = lazy(() => import('./pages/admin/AdminApp'));

function PageLoading() {
  return (
    <div style={{ display: 'flex', justifyContent: 'center', padding: 96 }}>
      <Spin size="large" tip="加载中…">
        <div style={{ minHeight: 80, minWidth: 200 }} />
      </Spin>
    </div>
  );
}

function ForbiddenPage() {
  return (
    <EmptyState
      title="没有访问权限"
      description="该页面需要管理员权限，如需开通请联系平台管理员。"
    />
  );
}

/** 情报详情路由包装：从 URL 取 insightId */
function InsightDetailRoute() {
  const { insightId } = useParams();
  return <InsightDetailPage insightId={insightId ?? ''} />;
}

/** 受保护路由：未登录跳 /login */
function RequireAuth({ children }: { children: React.ReactNode }) {
  const { user } = useAuth();
  const location = useLocation();
  if (!user) {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }
  return <>{children}</>;
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/sso/landing" element={<SsoLandingPage />} />
      <Route
        element={
          <RequireAuth>
            <AppLayoutShell />
          </RequireAuth>
        }
      >
        <Route path="/" element={<Navigate to="/news" replace />} />
        <Route path="/news" element={<NewsCenterPage />} />
        <Route path="/news/:contentId" element={<NewsCenterPage />} />
        <Route path="/analysis" element={<AnalysisPage />} />
        <Route path="/analysis/daily-brief" element={<AnalysisDailyBriefPage />} />
        <Route path="/analysis/insights" element={<InsightsListPage />} />
        <Route path="/analysis/insights/:insightId" element={<InsightDetailRoute />} />
        <Route path="/analysis/:tab" element={<AnalysisPage />} />
        <Route path="/supply-chain" element={<Navigate to="/supply-chain/materials" replace />} />
        <Route path="/supply-chain/:tab" element={<SupplyChainPage />} />
        <Route path="/profile" element={<ProfilePage />} />
        <Route path="/403" element={<ForbiddenPage />} />
        <Route
          path="/admin/*"
          element={
            <AdminRoute>
              <Suspense fallback={<PageLoading />}>
                <AdminApp />
              </Suspense>
            </AdminRoute>
          }
        />
        <Route path="*" element={<Navigate to="/news" replace />} />
      </Route>
    </Routes>
  );
}
