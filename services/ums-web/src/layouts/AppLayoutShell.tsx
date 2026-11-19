import { NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { Avatar, Badge, Dropdown } from 'antd';
import { BellOutlined, BulbOutlined, LogoutOutlined, ThunderboltOutlined, UserOutlined } from '@ant-design/icons';
import { useAuth } from '../auth/AuthContext';
import { useTheme } from '../theme/ThemeProvider';
import { QaRobot } from '../components/QaRobot';
import './shell.css';

const NAV_ITEMS = [
  { key: '/news', label: '资讯中心' },
  { key: '/analysis', label: '分析中心' },
] as const;

/** 分析中心二级导航（设计稿：红框范围=侧边栏，子菜单挂"分析中心"下） */
const ANALYSIS_SUB_ITEMS = [
  { key: '/analysis', label: '首页' },
  { key: '/analysis/policy', label: '政策与合规' },
  { key: '/analysis/market', label: '市场规模与趋势' },
  { key: '/analysis/industry', label: '行业与竞品' },
  { key: '/analysis/project', label: '项目与机会' },
] as const;

/** 顶栏页面标题：按一级路由映射；分析中心带二级页名（如"分析中心 - 首页"） */
function useTopBarTitle(): string {
  const { pathname } = useLocation();
  if (pathname.startsWith('/admin')) return '管理后台';
  if (pathname.startsWith('/analysis')) {
    const sub = ANALYSIS_SUB_ITEMS.find((i) => i.key === pathname);
    return sub && sub.key !== '/analysis' ? `分析中心 - ${sub.label}` : '分析中心';
  }
  if (pathname.startsWith('/profile')) return '个人中心';
  return '资讯中心';
}

/**
 * 应用壳（设计稿 v2）：左侧深藏青固定侧边栏 + 白色顶栏。
 * 侧边栏仅两个主导航：资讯中心 / 分析中心；管理后台入口仅 ADMIN 可见。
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

  return (
    <div className="app-shell">
      {/* 左侧固定侧边栏 */}
      <aside className="shell-sidebar">
        <div className="shell-logo">
          <span className="shell-logo-icon">
            <ThunderboltOutlined />
          </span>
          <div className="shell-logo-text">
            储能资讯平台
            <small>ESS INSIGHT</small>
          </div>
        </div>
        <nav className="shell-nav">
          {NAV_ITEMS.map((item) => (
            <NavLink key={item.key} to={item.key}>
              {item.label}
            </NavLink>
          ))}
          {isAdmin && <NavLink to="/admin">管理后台</NavLink>}
        </nav>
        <div className="shell-sidebar-foot">Jinko ESS · 内部参考</div>
      </aside>

      {/* 分析中心子侧边栏（独立第二列，紧贴主侧边栏右侧，仅分析中心路由显示） */}
      {pathname.startsWith('/analysis') && (
        <aside className="shell-subsidebar">
          <div className="shell-subsidebar-title">分析中心</div>
          <nav className="shell-subnav">
            {ANALYSIS_SUB_ITEMS.map((sub) => (
              <NavLink key={sub.key} to={sub.key} end>
                {sub.label}
              </NavLink>
            ))}
          </nav>
        </aside>
      )}

      {/* 主区域 */}
      <div className={pathname.startsWith('/analysis') ? 'shell-main has-subsidebar' : 'shell-main'}>
        <header className="shell-topbar">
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
              <Badge dot color="#2f6bff" offset={[-2, 2]}>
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
                style={{ backgroundColor: '#2f6bff', cursor: 'pointer' }}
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
