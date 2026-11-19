import { http, HttpResponse } from 'msw';

/**
 * DEV 兜底 mock：仅本地开发（后端 ums-main 未启动）时生效（main.tsx 只在 DEV 挂载 worker）。
 * 资讯中心 / 分析中心内容均由前端 AI 分析生成，不再请求信源数据接口；
 * 此处仅保留 /auth/login、/auth/me 免密本地登录兜底。生产构建不含任何 mock。
 */

const MOCK_USER = {
  userId: 'mock-user-1',
  username: 'demo',
  displayName: '演示用户',
  roles: ['ADMIN'] as const,
  provider: 'LOCAL',
  externalId: null,
};

export const handlers: import('msw').HttpHandler[] = [
  http.post('/api/auth/login', async ({ request }) => {
    const body = (await request.json().catch(() => ({}))) as { username?: string };
    return HttpResponse.json({
      token: 'mock-dev-token',
      user: { ...MOCK_USER, username: body.username?.trim() || 'demo' },
    });
  }),
  http.get('/api/auth/me', () => HttpResponse.json({ ...MOCK_USER })),
];
