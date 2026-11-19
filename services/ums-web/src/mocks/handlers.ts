import { http, HttpResponse, passthrough } from 'msw';

/**
 * DEV 兜底 mock（main.tsx 只在 DEV 挂载 worker）。生产构建不含任何 mock。
 *
 * 登录 / 会话接口的双态行为：
 * - 本地后端（vite proxy → :8080）在线：passthrough 放行到真实后端，
 *   返回真实 JWT —— 否则假 token 过不了后端 JWT 校验，所有 authenticated
 *   接口（分析中心 / 供应链等）401 → 前端清登录态 → 登录死循环。
 * - 后端离线：回退免密 mock 登录，保证纯前端开发不被阻塞。
 * 探测用的 /actuator/health 未注册 handler，按 bypass 直达网络（走 vite proxy）。
 */

const MOCK_USER = {
  userId: 'mock-user-1',
  username: 'demo',
  displayName: '演示用户',
  roles: ['ADMIN'] as const,
  provider: 'LOCAL',
  externalId: null,
};

async function backendUp(): Promise<boolean> {
  try {
    const res = await fetch('/actuator/health');
    return res.ok;
  } catch {
    return false;
  }
}

export const handlers: import('msw').HttpHandler[] = [
  http.post('/api/auth/login', async ({ request }) => {
    if (await backendUp()) {
      return passthrough();
    }
    const body = (await request.json().catch(() => ({}))) as { username?: string };
    return HttpResponse.json({
      token: 'mock-dev-token',
      user: { ...MOCK_USER, username: body.username?.trim() || 'demo' },
    });
  }),
  http.get('/api/auth/me', async () => {
    if (await backendUp()) {
      return passthrough();
    }
    return HttpResponse.json({ ...MOCK_USER });
  }),
];
