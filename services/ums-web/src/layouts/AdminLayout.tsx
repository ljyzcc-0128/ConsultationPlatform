import { useState } from 'react';
import { Link, NavLink, Outlet, useLocation } from 'react-router-dom';
import {
  DatabaseOutlined,
  ScheduleOutlined,
  ClockCircleOutlined,
  TeamOutlined,
  NotificationOutlined,
  FileSearchOutlined,
  InboxOutlined,
  ArrowLeftOutlined,
  LeftOutlined,
  RightOutlined,
} from '@ant-design/icons';

const MENU_ITEMS = [
  { key: 'sources', icon: <DatabaseOutlined />, label: '信源管理' },
  { key: 'tasks', icon: <ScheduleOutlined />, label: '采集任务' },
  { key: 'xxl-jobs', icon: <ClockCircleOutlined />, label: '定时任务' },
  { key: 'users', icon: <TeamOutlined />, label: '用户与权限' },
  { key: 'push', icon: <NotificationOutlined />, label: '推送管理' },
  { key: 'audit-logs', icon: <FileSearchOutlined />, label: '审计日志' },
  { key: 'crawler-logs', icon: <InboxOutlined />, label: '爬虫日志' },
];

/**
 * 管理后台布局：深色炭墨绿极简商务科技风侧栏（始终深色，独立于前台主题）。
 * 顶部 logo + 产品名；线性图标 + 文字菜单；选中为深祖母绿圆角高亮块；
 * 右侧纤细箭头可折叠为图标栏。视觉由 theme.css 的 .admin-* 控制。
 */
export function AdminLayout() {
  const { pathname } = useLocation();
  const selected = pathname.split('/')[2] ?? 'sources';
  const [collapsed, setCollapsed] = useState(false);

  return (
    <div className={`admin-shell${collapsed ? ' is-collapsed' : ''}`}>
      <aside className="admin-sider">
        <div className="admin-brand">
          <span className="admin-brand-mark">
            <img src="/brand-mark.png" alt="储能智讯" />
          </span>
          <span className="admin-brand-text">
            <strong>储能智讯</strong>
            <em>ESS DYNAMIS</em>
          </span>
        </div>

        <nav className="admin-nav">
          {MENU_ITEMS.map((item) => (
            <NavLink
              key={item.key}
              to={`/admin/${item.key}`}
              className={selected === item.key ? 'active' : ''}
              title={item.label}
            >
              <span className="admin-nav-icon">{item.icon}</span>
              <span className="admin-nav-label">{item.label}</span>
            </NavLink>
          ))}
        </nav>

        <Link to="/feed" className="admin-back" title="返回前台">
          <ArrowLeftOutlined />
          <span className="admin-nav-label">返回前台</span>
        </Link>

        <button
          type="button"
          className="admin-collapse"
          onClick={() => setCollapsed((v) => !v)}
          aria-label={collapsed ? '展开菜单' : '收起菜单'}
        >
          {collapsed ? <RightOutlined /> : <LeftOutlined />}
        </button>
      </aside>

      <div className="admin-content">
        <Outlet />
      </div>
    </div>
  );
}
