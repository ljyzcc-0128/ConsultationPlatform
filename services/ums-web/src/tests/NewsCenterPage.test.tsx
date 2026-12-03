import { beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import dayjs from 'dayjs';

vi.mock('../api/news', () => ({
  fetchNews: vi.fn(),
  fetchNewsDetail: vi.fn(),
  fetchLatestDataDate: vi.fn(),
}));

import { NewsCenterPage } from '../pages/news/NewsCenterPage';
import { fetchLatestDataDate, fetchNews, fetchNewsDetail } from '../api/news';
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
    policyPoints: null,
    industryImpact: null,
    companySuggestions: null,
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
  vi.mocked(fetchLatestDataDate).mockResolvedValue('2026-11-23');
  vi.mocked(fetchNews).mockResolvedValue(page());
  vi.mocked(fetchNewsDetail).mockResolvedValue(DETAIL);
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

  it('默认请求最新数据日（非客户端当天），更换日期后按新日期重新请求', async () => {
    renderAt('/news');

    await screen.findByText('欧盟发布新版储能法规');
    // 默认日期取后端最新数据日（采集资讯发布时间通常为前一天）
    expect(fetchLatestDataDate).toHaveBeenCalled();
    expect(fetchNews).toHaveBeenLastCalledWith(expect.objectContaining({ date: '2026-11-23' }));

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

  it('最新数据日接口失败时回退客户端当天', async () => {
    vi.mocked(fetchLatestDataDate).mockRejectedValue(new Error('网络异常'));
    renderAt('/news');

    const list = await screen.findByTestId('news-list');
    await within(list).findByText('欧盟发布新版储能法规');
    expect(fetchNews).toHaveBeenLastCalledWith(
      expect.objectContaining({ date: dayjs().format('YYYY-MM-DD') }),
    );
  });

  it('选定非最新日期且列表为空时提示最新数据日并可一键回到最新', async () => {
    vi.mocked(fetchLatestDataDate).mockResolvedValue('2026-11-23');
    vi.mocked(fetchNews).mockResolvedValue(page({ items: [], hasMore: false }));
    renderAt('/news?date=2026-11-01');

    expect(await screen.findByText(/最新数据日为 2026-11-23/)).toBeInTheDocument();
    await userEvent.click(screen.getByTestId('news-back-to-latest'));
    await waitFor(() =>
      expect(fetchNews).toHaveBeenLastCalledWith(expect.objectContaining({ date: '2026-11-23' })),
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
