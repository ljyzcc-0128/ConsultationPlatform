import { Route, Routes } from 'react-router-dom';
import { AdminLayout } from '../../layouts/AdminLayout';
import { AdminHomePage } from './AdminHomePage';
import { SourcesPage } from './SourcesPage';
import { TasksPage } from './TasksPage';
import { UsersPage } from './UsersPage';
import { PushPage } from './PushPage';
import { AuditLogsPage } from './AuditLogsPage';
import { CrawlerLogPage } from './CrawlerLogPage';
import { XxlJobsPage } from './XxlJobsPage';

/** 管理后台二级应用（懒加载入口在 App.tsx），普通用户不加载此 chunk */
export default function AdminApp() {
  return (
    <Routes>
      <Route element={<AdminLayout />}>
        <Route index element={<AdminHomePage />} />
        <Route path="overview" element={<AdminHomePage />} />
        <Route path="sources" element={<SourcesPage />} />
        <Route path="tasks" element={<TasksPage />} />
        <Route path="xxl-jobs" element={<XxlJobsPage />} />
        <Route path="users" element={<UsersPage />} />
        <Route path="push" element={<PushPage />} />
        <Route path="audit-logs" element={<AuditLogsPage />} />
        <Route path="crawler-logs" element={<CrawlerLogPage />} />
      </Route>
    </Routes>
  );
}
