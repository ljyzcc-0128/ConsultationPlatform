import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Badge, Drawer, Table, Tag, Typography } from 'antd';
import {
  ClockCircleOutlined,
  DatabaseOutlined,
  FileSearchOutlined,
  InboxOutlined,
  NotificationOutlined,
  RightOutlined,
  ScheduleOutlined,
  TeamOutlined,
} from '@ant-design/icons';
import { api } from '../../api/client';
import type { SchedulerStatus, CrawlTaskRecord, Source, AdminUser } from '../../api/types';
import { ErrorState } from '../../components/ErrorState';
import { ListSkeleton } from '../../components/ListSkeleton';
import { SourcesPage } from './SourcesPage';
import { TasksPage } from './TasksPage';
import { XxlJobsPage } from './XxlJobsPage';
import { UsersPage } from './UsersPage';
import { PushPage } from './PushPage';
import { AuditLogsPage } from './AuditLogsPage';
import { CrawlerLogPage } from './CrawlerLogPage';

/** 快捷入口卡片：点击后在右侧抽屉中弹出对应功能页（不再依赖左侧子菜单） */
const QUICK_ENTRIES = [
  { key: 'sources', label: '信源管理', sub: '管理新闻来源', icon: <DatabaseOutlined />, render: () => <SourcesPage /> },
  { key: 'tasks', label: '采集任务', sub: '配置采集任务', icon: <ScheduleOutlined />, render: () => <TasksPage /> },
  { key: 'xxl-jobs', label: '定时任务', sub: '任务调度管理', icon: <ClockCircleOutlined />, render: () => <XxlJobsPage /> },
  { key: 'users', label: '用户与权限', sub: '账号权限管理', icon: <TeamOutlined />, render: () => <UsersPage /> },
  { key: 'push', label: '推送管理', sub: '消息推送设置', icon: <NotificationOutlined />, render: () => <PushPage /> },
  { key: 'audit-logs', label: '审计日志', sub: '操作日志查询', icon: <FileSearchOutlined />, render: () => <AuditLogsPage /> },
  { key: 'crawler-logs', label: '爬虫日志', sub: '运行日志查看', icon: <InboxOutlined />, render: () => <CrawlerLogPage /> },
] as const;

type QuickEntry = (typeof QUICK_ENTRIES)[number];

const TASK_STATUS: Record<CrawlTaskRecord['status'], { text: string; color: 'green' | 'orange' | 'red' }> = {
  SUCCESS: { text: '成功', color: 'green' },
  PARTIAL: { text: '部分失败', color: 'orange' },
  FAILED: { text: '失败', color: 'red' },
};

/** 采集任务执行耗时（startedAt/finishedAt 为 "yyyy-MM-dd HH:mm:ss"） */
function durationText(r: CrawlTaskRecord): string {
  const start = new Date(r.startedAt.replace(' ', 'T')).getTime();
  const end = new Date(r.finishedAt.replace(' ', 'T')).getTime();
  const sec = Math.max(0, Math.round((end - start) / 1000));
  return sec >= 60 ? `${(sec / 60).toFixed(1)}min` : `${sec}s`;
}

/**
 * 管理后台首页总览（设计稿「系统管理与运维」）：
 * 快捷入口 7 卡 → 采集任务状态环形图 → 系统运行概况指标 → 最近任务执行记录。
 * 点击卡片/查看全部在右侧抽屉弹出对应功能页面。
 */
export function AdminHomePage() {
  const [active, setActive] = useState<QuickEntry | null>(null);

  const scheduler = useQuery({
    queryKey: ['admin-scheduler'],
    queryFn: () => api.get<never, SchedulerStatus>('/v1/admin/scheduler/status'),
    refetchInterval: 30_000,
  });
  const sources = useQuery({
    queryKey: ['admin-sources'],
    queryFn: () => api.get<never, Source[]>('/v1/admin/sources'),
  });
  const users = useQuery({
    queryKey: ['admin-users'],
    queryFn: () => api.get<never, AdminUser[]>('/v1/admin/users'),
  });
  const tasks = useQuery({
    queryKey: ['admin-tasks'],
    queryFn: () => api.get<never, CrawlTaskRecord[]>('/v1/admin/tasks'),
    refetchInterval: 30_000,
  });

  const sourceList = sources.data ?? [];
  const enabledCount = sourceList.filter((s) => s.crawlEnabled).length;
  const totalSources = sourceList.length;
  const percent = totalSources > 0 ? Math.round((enabledCount / totalSources) * 100) : 0;
  // 环形图：周长 2πr（r=54），stroke-dasharray 按百分比截取
  const circumference = 2 * Math.PI * 54;
  const dash = (circumference * percent) / 100;

  const recentTasks = [...(tasks.data ?? [])]
    .sort((a, b) => b.startedAt.localeCompare(a.startedAt))
    .slice(0, 5);

  const openByKey = (key: QuickEntry['key']) =>
    setActive(QUICK_ENTRIES.find((e) => e.key === key) ?? null);

  return (
    <>
      <div className="page-head">
        <div>
          <h1>系统管理与运维</h1>
          <div className="sub">信源、任务、账号与日志的统一管理入口，点击卡片在右侧打开功能页面</div>
        </div>
      </div>

      {/* 快捷入口：点击右侧弹出功能页 */}
      <div className="admin-home-quick">
        {QUICK_ENTRIES.map((item) => (
          <button
            key={item.key}
            type="button"
            className="admin-home-quick-card"
            onClick={() => setActive(item)}
          >
            <span className="admin-home-quick-icon">{item.icon}</span>
            <b>{item.label}</b>
            <small>{item.sub}</small>
          </button>
        ))}
      </div>

      {/* 采集任务状态 + 系统运行概况 */}
      <div className="admin-home-split">
        <div className="section-card admin-home-panel">
          <div className="section-head">
            <div className="section-title">采集任务状态</div>
          </div>
          {scheduler.isLoading || sources.isLoading ? (
            <ListSkeleton rows={2} />
          ) : scheduler.isError || sources.isError ? (
            <ErrorState
              error={scheduler.error ?? sources.error}
              onRetry={() => {
                scheduler.refetch();
                sources.refetch();
              }}
            />
          ) : (
            <div className="admin-home-collect">
              <div className="admin-home-donut">
                <svg viewBox="0 0 140 140" width="140" height="140" role="img" aria-label={`任务启用占比 ${percent}%`}>
                  <circle className="admin-home-donut-track" cx="70" cy="70" r="54" />
                  <circle
                    className="admin-home-donut-val"
                    cx="70"
                    cy="70"
                    r="54"
                    strokeDasharray={`${dash} ${circumference - dash}`}
                  />
                </svg>
                <div className="admin-home-donut-center">
                  <b>{percent}%</b>
                </div>
              </div>
              <div className="admin-home-collect-info">
                <div className="admin-home-collect-label">启用中</div>
                <div className="admin-home-collect-num">
                  {enabledCount} <span>/ {totalSources}</span>
                </div>
                <div className="admin-home-collect-desc">信源采集任务已启用</div>
                <div className="admin-home-collect-extra">
                  <Badge
                    status={(scheduler.data?.dueCount ?? 0) > 0 ? 'warning' : 'success'}
                    text={`到期待抓取 ${scheduler.data?.dueCount ?? 0} 个`}
                  />
                </div>
              </div>
            </div>
          )}
        </div>

        <div className="section-card admin-home-panel">
          <div className="section-head">
            <div className="section-title">系统运行概况</div>
          </div>
          {sources.isLoading || users.isLoading ? (
            <ListSkeleton rows={3} />
          ) : sources.isError || users.isError ? (
            <ErrorState
              error={sources.error ?? users.error}
              onRetry={() => {
                sources.refetch();
                users.refetch();
              }}
            />
          ) : (
            <div className="admin-home-stats">
              <div className="admin-home-stat">
                <small>信源总数</small>
                <b>{totalSources}</b>
              </div>
              <div className="admin-home-stat">
                <small>启用任务</small>
                <b>{enabledCount}</b>
              </div>
              <div className="admin-home-stat">
                <small>平台用户</small>
                <b>{users.data?.length ?? 0}</b>
              </div>
            </div>
          )}
        </div>
      </div>

      {/* 最近任务执行记录 */}
      <div className="section-card">
        <div className="section-head">
          <div className="section-title">任务执行记录</div>
          <a className="admin-home-view-all" onClick={() => openByKey('tasks')}>
            查看全部 <RightOutlined />
          </a>
        </div>
        {tasks.isLoading ? (
          <ListSkeleton rows={4} />
        ) : tasks.isError ? (
          <ErrorState error={tasks.error} onRetry={() => tasks.refetch()} />
        ) : (
          <Table<CrawlTaskRecord>
            rowKey="taskId"
            size="middle"
            dataSource={recentTasks}
            pagination={false}
            columns={[
              { title: '任务名称', dataIndex: 'sourceName', width: 200 },
              { title: '执行时间', dataIndex: 'startedAt', width: 180 },
              {
                title: '状态', dataIndex: 'status', width: 110,
                render: (v: CrawlTaskRecord['status']) => {
                  const meta = TASK_STATUS[v];
                  return <Tag color={meta.color}>{meta.text}</Tag>;
                },
              },
              { title: '采集数量', dataIndex: 'fetched', width: 110 },
              { title: '入库数量', dataIndex: 'published', width: 110 },
              {
                title: '耗时', width: 100,
                render: (_, r) => <Typography.Text type="secondary">{durationText(r)}</Typography.Text>,
              },
            ]}
          />
        )}
      </div>

      {/* 功能页抽屉：从右侧弹出，承载真实管理页面 */}
      <Drawer
        placement="right"
        open={active !== null}
        onClose={() => setActive(null)}
        title={active?.label}
        width="min(1080px, 94vw)"
        destroyOnClose
        rootClassName="admin-drawer"
      >
        {active && <div className="admin-drawer-body">{active.render()}</div>}
      </Drawer>
    </>
  );
}
