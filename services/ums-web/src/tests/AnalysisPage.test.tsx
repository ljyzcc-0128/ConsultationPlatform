import { beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

vi.mock('../api/insight', () => ({
  fetchInsights: vi.fn(),
  fetchDimensionBrief: vi.fn(),
  fetchInsightStats: vi.fn(),
  fetchInsightDetail: vi.fn(),
}));

// AnalysisPage 首次进入会解析"最新数据日"作为默认筛选日期（api/news）
vi.mock('../api/news', () => ({
  fetchLatestDataDate: vi.fn(),
}));

import { AnalysisPage } from '../pages/analysis/AnalysisPage';
import { ThemeProvider } from '../theme/ThemeProvider';
import { fetchLatestDataDate } from '../api/news';
import { fetchDimensionBrief, fetchInsights } from '../api/insight';
import type { DimensionBrief, InsightListItem, InsightPage } from '../api/insight';

/** 可发布情报（模拟真实数据形态：分类对齐四维度映射） */
const INSIGHTS: InsightListItem[] = [
  {
    insightId: 'i-1',
    title: '辽宁发布电网侧独立储能电站可靠容量补偿机制',
    region: '中国',
    country: '中国',
    category: '政策与监管',
    eventDate: '2026-11-10',
    policyStatus: 'Published',
    projectStatus: null,
    relevance: 'R3',
    importance: 'P1',
    noveltyLevel: 'N3',
    publishStatus: 'READY',
    summary: '2027年按370元/kW·年执行（媒体转述，原文口径待核）。',
    analysisAsOf: '2026-11-20T10:00:00',
  },
  {
    insightId: 'i-2',
    title: 'Sungrow等公司宣布超过4GWh的储能合作协议和订单',
    region: '全球',
    country: null,
    category: '竞争格局与供应链',
    eventDate: '2026-11-10',
    policyStatus: null,
    projectStatus: null,
    relevance: 'R2',
    importance: 'P2',
    noveltyLevel: 'N3',
    publishStatus: 'READY',
    summary: '合作协议口径，不等同于确认交付量。',
    analysisAsOf: '2026-11-20T10:00:00',
  },
  {
    insightId: 'i-3',
    title: '广州市发布新型储能电站推荐布局清单',
    region: '中国',
    country: '中国',
    category: '项目与招投标',
    eventDate: '2026-11-10',
    policyStatus: 'Published',
    projectStatus: null,
    relevance: 'R3',
    importance: 'P2',
    noveltyLevel: 'N3',
    publishStatus: 'READY',
    summary: '电网侧集中式储能43个；推荐清单不等于采购量。',
    analysisAsOf: '2026-11-20T10:00:00',
  },
];

const INSIGHT_PAGE: InsightPage = { page: 1, size: 100, total: 3, items: INSIGHTS };

const POLICY_BRIEF: DimensionBrief = {
  id: 1,
  dimension: 'policy',
  briefDate: '2026-11-20',
  content: '辽宁省发布电网侧独立储能电站补偿机制，吉林发布独立储能参与调频市场细则。',
  eventCount: 1,
  p1Count: 1,
  p2Count: 0,
  p3Count: 0,
  sourceInsights: '["i-1"]',
  aiModel: 'glm-4-flash',
};

function renderAt(path: string) {
  return render(
    <ThemeProvider>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="/analysis/:tab" element={<AnalysisPage />} />
          <Route path="/analysis" element={<AnalysisPage />} />
          <Route path="/analysis/insights/:insightId" element={<div>DETAIL_PAGE</div>} />
        </Routes>
      </MemoryRouter>
    </ThemeProvider>,
  );
}

beforeEach(() => {
  cleanup();
  vi.clearAllMocks();
  vi.mocked(fetchLatestDataDate).mockResolvedValue('2026-11-23');
});

describe('分析中心首页（四大分析维度概览，事件情报统计）', () => {
  it('渲染四维度概览卡片：事件数/P1 统计与维度描述', async () => {
    vi.mocked(fetchInsights).mockResolvedValue(INSIGHT_PAGE);
    renderAt('/analysis');

    expect(await screen.findByText('四大分析维度概览')).toBeInTheDocument();
    expect(screen.getByText('政策与合规')).toBeInTheDocument();
    expect(screen.getByText('市场规模与趋势')).toBeInTheDocument();
    expect(screen.getByText('行业与竞品')).toBeInTheDocument();
    expect(screen.getByText('项目与机会')).toBeInTheDocument();
    // 政策维度 1 条事件（i-1）
    expect(screen.getByTestId('dimension-stats-policy').textContent).toContain('事件');
    expect(screen.getByTestId('dimension-stats-policy').textContent).toContain('1');
  });

  it('点击维度标题进入对应维度子页', async () => {
    vi.mocked(fetchInsights).mockResolvedValue(INSIGHT_PAGE);
    vi.mocked(fetchDimensionBrief).mockResolvedValue(POLICY_BRIEF);
    renderAt('/analysis');

    await userEvent.click(await screen.findByRole('button', { name: '政策与合规' }));
    expect(await screen.findByText('每日分析')).toBeInTheDocument();
  });

  it('接口失败时显示错误空态', async () => {
    vi.mocked(fetchInsights).mockRejectedValue(new Error('网络异常'));
    renderAt('/analysis');

    expect(await screen.findByText('分析数据加载失败')).toBeInTheDocument();
  });

  it('暂无数据时显示空态提示', async () => {
    vi.mocked(fetchInsights).mockResolvedValue({ page: 1, size: 100, total: 0, items: [] });
    renderAt('/analysis');

    expect(await screen.findByText(/暂无分析数据/)).toBeInTheDocument();
  });
});

describe('维度子页（每日综述 + 事件情报）', () => {
  it('渲染每日综述与本维度事件情报卡片，点击卡片进详情', async () => {
    vi.mocked(fetchDimensionBrief).mockResolvedValue(POLICY_BRIEF);
    vi.mocked(fetchInsights).mockResolvedValue(INSIGHT_PAGE);
    renderAt('/analysis/policy');

    expect(await screen.findByText('每日分析')).toBeInTheDocument();
    expect(screen.getByText(POLICY_BRIEF.content)).toBeInTheDocument();
    // 政策维度事件卡片（i-1）
    expect(await screen.findByText('事件情报 · 1 条')).toBeInTheDocument();
    expect(screen.getByText('辽宁发布电网侧独立储能电站可靠容量补偿机制')).toBeInTheDocument();

    await userEvent.click(screen.getByText('辽宁发布电网侧独立储能电站可靠容量补偿机制'));
    await waitFor(() => expect(screen.getByText('DETAIL_PAGE')).toBeInTheDocument());
  });

  it('综述未生成时展示占位说明，事件情报仍展示', async () => {
    vi.mocked(fetchDimensionBrief).mockRejectedValue(new Error('404'));
    vi.mocked(fetchInsights).mockResolvedValue(INSIGHT_PAGE);
    renderAt('/analysis/industry');

    expect(await screen.findByText('事件情报 · 1 条')).toBeInTheDocument();
    expect(screen.getByText('Sungrow等公司宣布超过4GWh的储能合作协议和订单')).toBeInTheDocument();
    expect(screen.getByText(/分析尚未生成/)).toBeInTheDocument();
  });

  it('维度无事件时展示空态说明', async () => {
    vi.mocked(fetchDimensionBrief).mockRejectedValue(new Error('404'));
    vi.mocked(fetchInsights).mockResolvedValue(INSIGHT_PAGE);
    renderAt('/analysis/market');

    expect(await screen.findByText(/暂无事件情报/)).toBeInTheDocument();
  });
});
