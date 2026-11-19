import { beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

vi.mock('../api/analysis', () => ({
  fetchAnalysisOverview: vi.fn(),
  fetchDimensionDetail: vi.fn(),
}));
vi.mock('../components/LazyChart', () => ({
  LazyChart: () => <div data-testid="lazy-chart" />,
}));

import { AnalysisPage } from '../pages/analysis/AnalysisPage';
import { ThemeProvider } from '../theme/ThemeProvider';
import { fetchAnalysisOverview, fetchDimensionDetail } from '../api/analysis';
import type { AnalysisOverview, DimensionDetail } from '../api/analysis';

const OVERVIEW: AnalysisOverview = {
  total: 12,
  avgScore: 66.5,
  highImpactCount: 3,
  latestPublishDate: '2026-11-10',
  dimensionCounts: {
    政策与合规: 4,
    市场规模与趋势: 3,
    行业与竞品: 2,
    项目与机会: 3,
  },
  regionCounts: { 中国: 12 },
  monthly: [{ month: '2026-11', dimension: '政策与合规', count: 4 }],
  topNews: [
    {
      articleId: 'a-1',
      title: '欧盟发布新版储能法规',
      summary: null,
      sourceName: 'ES News',
      publishDate: '2026-11-10',
      region: '欧洲',
      importanceScore: 92,
    },
  ],
};

const DIMENSION_DETAIL: DimensionDetail = {
  dimension: '政策与合规',
  total: 4,
  highImpactCount: 2,
  regionCount: 1,
  avgScore: 71.5,
  regionCounts: { 中国: 4 },
  monthly: [{ month: '2026-11', dimension: '政策与合规', count: 4 }],
  topNews: [
    {
      articleId: 'a-1',
      title: '欧盟发布新版储能法规',
      summary: null,
      sourceName: 'ES News',
      publishDate: '2026-11-10',
      region: '欧洲',
      importanceScore: 92,
    },
  ],
};

function renderAt(path: string) {
  return render(
    <ThemeProvider>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/analysis/:tab" element={<AnalysisPage />} />
          <Route path="/analysis" element={<AnalysisPage />} />
          <Route path="/news" element={<div>NEWS_PAGE</div>} />
        </Routes>
      </MemoryRouter>
    </ThemeProvider>,
  );
}

beforeEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('分析中心首页（四大分析维度概览）', () => {
  beforeEach(() => {
    vi.mocked(fetchDimensionDetail).mockResolvedValue(DIMENSION_DETAIL);
  });

  it('渲染四维度概览卡片：计数、描述与重点关注', async () => {
    vi.mocked(fetchAnalysisOverview).mockResolvedValue(OVERVIEW);
    renderAt('/analysis');

    expect(await screen.findByText('四大分析维度概览')).toBeInTheDocument();
    expect(screen.getByText('政策与合规')).toBeInTheDocument();
    expect(screen.getByText('市场规模与趋势')).toBeInTheDocument();
    expect(screen.getByText('行业与竞品')).toBeInTheDocument();
    expect(screen.getByText('项目与机会')).toBeInTheDocument();
    expect(screen.getByText('补贴退坡与市场化机制')).toBeInTheDocument();
    expect(screen.getByText('表前/表后装机结构')).toBeInTheDocument();
    expect(screen.getByText('头部厂商海外布局')).toBeInTheDocument();
    expect(screen.getByText('并网排队与付款条件')).toBeInTheDocument();
  });

  it('点击维度计数跳转资讯中心并携带维度筛选', async () => {
    vi.mocked(fetchAnalysisOverview).mockResolvedValue(OVERVIEW);
    renderAt('/analysis');

    const countBadge = await screen.findByRole('button', { name: '政策与合规 4 条' });
    await userEvent.click(countBadge);

    await waitFor(() => expect(screen.getByText('NEWS_PAGE')).toBeInTheDocument());
  });

  it('点击重点关注条目跳转资讯中心（维度 + 关键词检索）', async () => {
    vi.mocked(fetchAnalysisOverview).mockResolvedValue(OVERVIEW);
    renderAt('/analysis');

    await userEvent.click(await screen.findByText('补贴退坡与市场化机制'));
    await waitFor(() => expect(screen.getByText('NEWS_PAGE')).toBeInTheDocument());
  });

  it('点击维度标题进入对应维度子页', async () => {
    vi.mocked(fetchAnalysisOverview).mockResolvedValue(OVERVIEW);
    renderAt('/analysis');

    await userEvent.click(await screen.findByRole('button', { name: '政策与合规' }));
    expect(await screen.findByText('关键指标')).toBeInTheDocument();
  });

  it('接口失败时显示错误空态', async () => {
    vi.mocked(fetchAnalysisOverview).mockRejectedValue(new Error('网络异常'));
    renderAt('/analysis');

    expect(await screen.findByText('分析数据加载失败')).toBeInTheDocument();
  });

  it('暂无数据时显示空态提示', async () => {
    vi.mocked(fetchAnalysisOverview).mockResolvedValue({
      ...OVERVIEW,
      total: 0,
      dimensionCounts: {},
      regionCounts: {},
      monthly: [],
      topNews: [],
    });
    renderAt('/analysis');

    expect(await screen.findByText('暂无分析数据')).toBeInTheDocument();
  });
});

describe('维度子页（统计 + Top 资讯）', () => {
  it('渲染关键指标与 Top 资讯列表', async () => {
    vi.mocked(fetchDimensionDetail).mockResolvedValue(DIMENSION_DETAIL);
    renderAt('/analysis/policy');

    expect(await screen.findByText('关键指标')).toBeInTheDocument();
    expect(screen.getByText('4')).toBeInTheDocument();
    expect(screen.getByText('维度概览')).toBeInTheDocument();
    expect(screen.getByText('欧盟发布新版储能法规')).toBeInTheDocument();
  });

  it('点击 Top 资讯条目跳转资讯中心并携带维度筛选', async () => {
    vi.mocked(fetchDimensionDetail).mockResolvedValue(DIMENSION_DETAIL);
    renderAt('/analysis/policy');

    await userEvent.click(await screen.findByText('欧盟发布新版储能法规'));
    await waitFor(() => expect(screen.getByText('NEWS_PAGE')).toBeInTheDocument());
  });

  it('维度无数据时显示空态', async () => {
    vi.mocked(fetchDimensionDetail).mockResolvedValue({
      ...DIMENSION_DETAIL,
      total: 0,
      topNews: [],
    });
    renderAt('/analysis/policy');

    expect(await screen.findByText('政策与合规 · 暂无分析数据')).toBeInTheDocument();
  });
});
