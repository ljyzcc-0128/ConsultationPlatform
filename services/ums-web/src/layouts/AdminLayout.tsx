import { Outlet } from 'react-router-dom';

/**
 * 管理后台布局：二级导航已并入左侧主导航（AppLayoutShell 的「管理后台」下拉分组），
 * 此处仅保留内容容器，供后台各页通过 Outlet 渲染。
 */
export function AdminLayout() {
  return (
    <div className="admin-shell">
      <div className="admin-content">
        <Outlet />
      </div>
    </div>
  );
}
