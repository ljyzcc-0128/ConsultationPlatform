import { beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import dayjs from 'dayjs';

vi.mock('../api/news', () => ({
  fetchNews: vi.fn(),
  fetchNewsDetail: vi.fn(),
}));

vi.mock('../api/insight', () => ({
  fetchInsightStats: vi.fn(),
}));

import { NewsCenterPage } from '../pages/news/NewsCenterPage';
import { fetchNews, fetchNewsDetail } from '../api/news';
import { fetchInsightStats } from '../api/insight';
import type { NewsDetail, NewsItem, NewsPage } from '../api/news';

const ITEM: NewsItem = {
  articleId: 'a-1',
  sourceId: 's-1',
  sourceName: 'ES News',
  title: '欧盟发布新版储能法规',
  originalUrl: 'https://example.com/a-1',
  publishDate: '2026-11-10',
  publishTime: null,
  author: null,
  language: 'zh',
  category: ['BESS'],
  summary: '欧盟新版储能法规明确并网与本地化要求。',
  duplicateGroupId: null,
  region: '欧洲',
  dimension: '政策与合规',
  importanceScore: 92,
};

const DETAIL: NewsDetail = {
  ...ITEM,
  body: '正文内容',
  analysis: {
    region: '欧洲',
    dimension: '政策与合规',
    coreViews: ['并网准入趋严', '本地化率要求提高'],
    impact: '影响欧洲市场准入节奏。',
    opportunity: '合规咨询与本地产能合作机会。',
    importanceScore: 92,
  },
};

function page(overrides: Partial<NewsPage> = {}): NewsPage {
  return { items: [ITEM], nextCursor: null, hasMore: false, ...overrides };
}

function renderAt(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/news" element={<NewsCenterPage />} />
        <Route path="/news/:contentId" element={<NewsCenterPage />} />
      </Routes>
    </MemoryRouter>,
  );
}

beforeEach(() => {
  cleanup();
  vi.clearAllMocks();
  vi.mocked(fetchNews).mockResolvedValue(page());
  vi.mocked(fetchNewsDetail).mockResolvedValue(DETAIL);
  // 事件情报条：默认无情报（不渲染 insight-strip）
  vi.mocked(fetchInsightStats).mockResolvedValue({
    total: 0,
    readyCount: 0,
    countryCount: 0,
    byImportance: {},
    byPolicyStatus: {},
    byCategory: {},
    byRegion: {},
    byPublishStatus: {},
    monthly: [],
    latest: [],
  });
});

describe('资讯中心（真实接口 + 服务端筛选）', () => {
  it('渲染真实资讯列表与 AI 分析详情', async () => {
    renderAt('/news');

    const list = await screen.findByTestId('news-list');
    expect(await within(list).findByText('欧盟发布新版储能法规')).toBeInTheDocument();
    expect(screen.getAllByText('政策与合规').length).toBeGreaterThan(0);
    await waitFor(() =>
      expect(screen.getByText('并网准入趋严')).toBeInTheDocument(),
    );
    expect(fetchNewsDetail).toHaveBeenCalledWith('a-1');
  });

  it('搜索与筛选走服务端参数', async () => {
    renderAt('/news?q=储能&region=欧洲&dim=政策与合规');

    await screen.findByText('欧盟发布新版储能法规');
    expect(fetchNews).toHaveBeenCalledWith(
      expect.objectContaining({ q: '储能', region: '欧洲', dimension: '政策与合规' }),
    );
  });

  it('默认只请求当天数据，更换日期后按新日期重新请求', async () => {
    renderAt('/news');

    await screen.findByText('欧盟发布新版储能法规');
    const today = dayjs().format('YYYY-MM-DD');
    expect(fetchNews).toHaveBeenLastCalledWith(expect.objectContaining({ date: today }));

    // 更换日期 → 按新日期重新请求（antd DatePicker 输入后失焦提交）
    const input = screen.getByTestId('news-date-picker') as HTMLInputElement;
    fireEvent.change(input, { target: { value: '2026-11-10' } });
    fireEvent.blur(input);
    await waitFor(() =>
      expect(fetchNews).toHaveBeenLastCalledWith(
        expect.objectContaining({ date: '2026-11-10' }),
      ),
    );
  });

  it('hasMore 时展示加载更多并追加下一页', async () => {
    const next: NewsItem = { ...ITEM, articleId: 'a-2', title: '美国 ITC 新政落地' };
    vi.mocked(fetchNews)
      .mockResolvedValueOnce(page({ hasMore: true, nextCursor: 'cur-1' }))
      .mockResolvedValueOnce(page({ items: [next] }));
    renderAt('/news');

    const btn = await screen.findByRole('button', { name: /加载更多/ });
    await userEvent.click(btn);
    expect(await screen.findByText('美国 ITC 新政落地')).toBeInTheDocument();
    expect(fetchNews).toHaveBeenLastCalledWith(expect.objectContaining({ cursor: 'cur-1' }));
  });

  it('列表为空时展示空态', async () => {
    vi.mocked(fetchNews).mockResolvedValue(page({ items: [], hasMore: false }));
    renderAt('/news');

    expect(await screen.findByText('没有符合条件的资讯')).toBeInTheDocument();
  });

  it('接口失败时展示错误空态', async () => {
    vi.mocked(fetchNews).mockRejectedValue(new Error('网络异常'));
    renderAt('/news');

    expect(await screen.findByText('资讯加载失败')).toBeInTheDocument();
  });
});

describe('资讯直达详情（分析中心"查看来源资讯原文"跳转 /news/:id）', () => {
  it('只展示 URL 指定资讯的详情，不渲染列表与筛选', async () => {
    renderAt('/news/a-1');

    expect(await screen.findByText('正文内容')).toBeInTheDocument();
    expect(screen.getAllByText('欧盟发布新版储能法规').length).toBeGreaterThan(0);
    expect(fetchNewsDetail).toHaveBeenCalledWith('a-1');
    expect(fetchNews).not.toHaveBeenCalled();
    expect(screen.queryByTestId('news-list')).not.toBeInTheDocument();
    expect(screen.queryByTestId('news-search')).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: '← 返回资讯列表' })).toBeInTheDocument();
  });

  it('直达资讯不存在时展示未找到提示', async () => {
    vi.mocked(fetchNewsDetail).mockRejectedValue(new Error('404'));
    renderAt('/news/not-exist');

    expect(await screen.findByText('未找到该资讯')).toBeInTheDocument();
  });
});
