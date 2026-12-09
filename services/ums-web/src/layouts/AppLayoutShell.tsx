import { NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useEffect, useState } from 'react';
import { Avatar, Badge, Dropdown } from 'antd';
import {
  AppstoreOutlined,
  BellOutlined,
  BulbOutlined,
  CarryOutOutlined,
  ClockCircleOutlined,
  ClusterOutlined,
  DatabaseOutlined,
  DownOutlined,
  FileSearchOutlined,
  HomeOutlined,
  InboxOutlined,
  LineChartOutlined,
  LogoutOutlined,
  MenuOutlined,
  NotificationOutlined,
  SafetyCertificateOutlined,
  ScheduleOutlined,
  SettingOutlined,
  ShopOutlined,
  TeamOutlined,
  UserOutlined,
} from '@ant-design/icons';
import { useAuth } from '../auth/AuthContext';
import { useTheme } from '../theme/ThemeProvider';
import { QaRobot } from '../components/QaRobot';
import './shell.css';

/** 侧边栏导航子项（内联缩进展示，不再使用独立二级侧边栏） */
type NavChild = { key: string; label: string; icon: React.ReactNode; end?: boolean };
type NavItem = { key: string; label: string; icon: React.ReactNode; children?: readonly NavChild[] };

/** 分析中心子项（与 /analysis/:tab 路由对应） */
const ANALYSIS_SUB_ITEMS: readonly NavChild[] = [
  { key: '/analysis', label: '首页', icon: <HomeOutlined />, end: true },
  { key: '/analysis/policy', label: '政策与合规', icon: <SafetyCertificateOutlined /> },
  { key: '/analysis/market', label: '市场规模与趋势', icon: <LineChartOutlined /> },
  { key: '/analysis/industry', label: '行业与竞品', icon: <ShopOutlined /> },
  { key: '/analysis/project', label: '项目与机会', icon: <CarryOutOutlined /> },
];

/** 供应链子项（与 /supply-chain/:tab 路由对应） */
const SUPPLY_SUB_ITEMS: readonly NavChild[] = [
  { key: '/supply-chain/materials', label: '原材料市场', icon: <ClusterOutlined /> },
  { key: '/supply-chain/inventory', label: '供需与库存', icon: <AppstoreOutlined /> },
  { key: '/supply-chain/suppliers', label: '供应商档案', icon: <ShopOutlined /> },
];

/** 侧边栏导航：一级项可展开子菜单（手风琴，单开） */
const NAV_ITEMS: readonly NavItem[] = [
  { key: '/news', label: '资讯中心', icon: <AppstoreOutlined /> },
  { key: '/analysis', label: '分析中心', icon: <HomeOutlined />, children: ANALYSIS_SUB_ITEMS },
  { key: '/supply-chain', label: '供应链', icon: <ClusterOutlined />, children: SUPPLY_SUB_ITEMS },
];

/** 管理后台子项（与 /admin/:tab 路由对应，并入主导航下拉，仅 ADMIN 可见） */
const ADMIN_SUB_ITEMS: readonly NavChild[] = [
  { key: '/admin/sources', label: '信源管理', icon: <DatabaseOutlined /> },
  { key: '/admin/tasks', label: '采集任务', icon: <ScheduleOutlined /> },
  { key: '/admin/xxl-jobs', label: '定时任务', icon: <ClockCircleOutlined /> },
  { key: '/admin/users', label: '用户与权限', icon: <TeamOutlined /> },
  { key: '/admin/push', label: '推送管理', icon: <NotificationOutlined /> },
  { key: '/admin/audit-logs', label: '审计日志', icon: <FileSearchOutlined /> },
  { key: '/admin/crawler-logs', label: '爬虫日志', icon: <InboxOutlined /> },
];

/** 管理后台分组项（并入主导航，随 ADMIN 角色展示） */
const ADMIN_NAV_ITEM: NavItem = {
  key: '/admin',
  label: '管理后台',
  icon: <SettingOutlined />,
  children: ADMIN_SUB_ITEMS,
};

/** 当前路由所属的可折叠分组（无子菜单的一级项不算分组） */
function groupKeyOf(pathname: string): string | null {
  const hit = [...NAV_ITEMS, ADMIN_NAV_ITEM].find(
    (item) => item.children && pathname.startsWith(item.key),
  );
  return hit ? hit.key : null;
}

/** 顶栏页面标题：按一级路由映射；二级模块带子页名（如"分析中心 - 首页"） */
function useTopBarTitle(): string {
  const { pathname } = useLocation();
  if (pathname.startsWith('/admin')) return '管理后台';
  if (pathname.startsWith('/analysis')) {
    const sub = ANALYSIS_SUB_ITEMS.find((i) => i.key === pathname);
    return sub && sub.key !== '/analysis' ? `分析中心 - ${sub.label}` : '分析中心';
  }
  if (pathname.startsWith('/supply-chain')) {
    const sub = SUPPLY_SUB_ITEMS.find((i) => i.key === pathname);
    return sub ? `供应链看板 - ${sub.label}` : '供应链看板';
  }
  if (pathname.startsWith('/profile')) return '个人中心';
  return '资讯中心';
}

/**
 * 应用壳：左侧深炭墨绿渐变的固定侧边栏 + 白色顶栏。
 * 侧边栏主导航：资讯中心 / 分析中心 / 供应链；管理后台入口仅 ADMIN 可见。
 * 顶栏：页面标题 + 通知铃铛 + 主题切换 + 用户头像下拉（个人中心 / 退出登录）。
 */
export function AppLayoutShell() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const { theme, toggleTheme } = useTheme();
  const isAdmin = user?.roles.includes('ADMIN') ?? false;
  const title = useTopBarTitle();
  const { pathname } = useLocation();

  /**
   * 退出登录：先清本地 JWT（业务系统会话，IAM 文档 2.4 要求先注销本地会话），
   * LOCAL 用户直接回登录页；IAM/SSO 用户再整页跳转后端 /api/auth/sso/logout，
   * 由后端 302 到 IAM 全局注销端点（logout.html?redirectUrl=登录页）注销晶彩全局会话。
   */
  const handleLogout = () => {
    logout();
    if (user?.provider === 'LOCAL') {
      navigate('/login');
      return;
    }
    window.location.href =
      '/api/auth/sso/logout?redirect=' +
      encodeURIComponent(window.location.origin + '/login');
  };

  // 演示模式（URL 带 ?demo=1）下侧边栏跳转保持该参数，避免切页后掉出 mock 版式
  const demoSuffix = new URLSearchParams(window.location.search).has('demo') ? '?demo=1' : '';
  const withDemo = (path: string) => (demoSuffix ? `${path}${demoSuffix}` : path);

  // 管理后台入口仅 ADMIN 可见，并入主导航（可展开下拉分组）
  const navItems = isAdmin ? [...NAV_ITEMS, ADMIN_NAV_ITEM] : NAV_ITEMS;

  // 手风琴展开状态：默认展开当前路由所属分组，路由变化自动跟随
  const [openKey, setOpenKey] = useState<string | null>(() => groupKeyOf(pathname));
  useEffect(() => {
    setOpenKey(groupKeyOf(pathname));
  }, [pathname]);

  // H5（钉钉内置浏览器/窄屏）抽屉导航：路由变化或点击遮罩自动收起
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  useEffect(() => {
    setMobileNavOpen(false);
  }, [pathname]);

  return (
    <div className={`app-shell ${mobileNavOpen ? 'nav-open' : ''}`}>
      {/* 窄屏抽屉遮罩（桌面端隐藏） */}
      <div
        className="shell-nav-overlay"
        onClick={() => setMobileNavOpen(false)}
        aria-hidden={!mobileNavOpen}
      />
      {/* 左侧固定侧边栏（窄屏转为抽屉，shell-menu-btn 触发） */}
      <aside className={`shell-sidebar ${mobileNavOpen ? 'is-mobile-open' : ''}`}>
        <div className="shell-logo">
          <span className="shell-logo-icon">
            <img src="/brand-mark.png" alt="储能智讯" />
          </span>
          <div className="shell-logo-text">
            储能智讯
            <small>ESS DYNAMIS</small>
          </div>
        </div>
        <nav className="shell-nav">
          {navItems.map((item) =>
            item.children ? (
              // 可折叠分组：标题行切换展开，子项内联缩进（对齐设计稿深绿菜单）
              <div key={item.key} className="shell-nav-group">
                <button
                  type="button"
                  className={[
                    'shell-nav-item',
                    'shell-nav-parent',
                    openKey === item.key ? 'is-open' : '',
                    pathname.startsWith(item.key) ? 'is-active-group' : '',
                  ].filter(Boolean).join(' ')}
                  onClick={() => setOpenKey((cur) => (cur === item.key ? null : item.key))}
                >
                  <span className="shell-nav-icon">{item.icon}</span>
                  {item.label}
                  <DownOutlined className="shell-nav-chev" />
                </button>
                {openKey === item.key && (
                  <div className="shell-nav-children">
                    {item.children.map((sub) => (
                      <NavLink key={sub.key} to={withDemo(sub.key)} end={sub.end} className="shell-nav-child">
                        <span className="shell-nav-icon">{sub.icon}</span>
                        {sub.label}
                      </NavLink>
                    ))}
                  </div>
                )}
              </div>
            ) : (
              // 无子菜单的一级项：直接跳转
              <NavLink key={item.key} to={withDemo(item.key)} className="shell-nav-item">
                <span className="shell-nav-icon">{item.icon}</span>
                {item.label}
              </NavLink>
            ),
          )}
        </nav>
        <div className="shell-sidebar-foot">Jinko ESS · 内部参考</div>
      </aside>

      {/* 主区域 */}
      <div className="shell-main">
        <header className="shell-topbar">
          {/* 窄屏汉堡按钮：展开侧边栏抽屉（桌面端隐藏） */}
          <button
            className="shell-menu-btn"
            type="button"
            aria-label="打开导航菜单"
            onClick={() => setMobileNavOpen(true)}
          >
            <MenuOutlined />
          </button>
          <div className="shell-topbar-title">{title}</div>
          <div className="shell-topbar-right">
            <button
              className="shell-icon-btn"
              type="button"
              onClick={toggleTheme}
              aria-label="切换主题"
              title={theme === 'cool' ? '切换亮色版' : '切换暗色版'}
            >
              <BulbOutlined />
            </button>
            <button className="shell-icon-btn" type="button" aria-label="通知" title="通知中心">
              <Badge dot color="#16a34a" offset={[-2, 2]}>
                <BellOutlined style={{ fontSize: 18 }} />
              </Badge>
            </button>
            <Dropdown
              trigger={['click']}
              placement="bottomRight"
              menu={{
                items: [
                  { key: 'profile', icon: <UserOutlined />, label: '个人中心' },
                  { type: 'divider' },
                  { key: 'logout', icon: <LogoutOutlined />, label: '退出登录' },
                ],
                onClick: ({ key }) => {
                  if (key === 'profile') {
                    navigate('/profile');
                  } else if (key === 'logout') {
                    handleLogout();
                  }
                },
              }}
            >
              <Avatar
                style={{ backgroundColor: '#16a34a', cursor: 'pointer' }}
                aria-label="用户菜单"
              >
                {(user?.displayName || user?.username || '用').slice(0, 1)}
              </Avatar>
            </Dropdown>
          </div>
        </header>

        <main className="shell-content">
          <Outlet />
        </main>
      </div>

      {/* AI 智能问答悬浮机器人（可拖动，登录用户可见） */}
      <QaRobot />
    </div>
  );
}
