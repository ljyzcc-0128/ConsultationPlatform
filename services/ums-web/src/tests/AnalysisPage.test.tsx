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

// 竞品页（industry 维度内嵌）接口 mock
vi.mock('../api/competitor', () => ({
  fetchCompetitorOverview: vi.fn(),
}));

// 分析中心首页（态势总览）接口 mock
vi.mock('../api/analysisHome', () => ({
  fetchAnalysisHomeOverview: vi.fn(),
}));

// 首页供应链动态品类数据（原材料市场接口）：默认失败走总览锂价回退
vi.mock('../api/supplyChain', () => ({
  fetchMaterials: vi.fn(),
}));

import { AnalysisPage } from '../pages/analysis/AnalysisPage';
import { ThemeProvider } from '../theme/ThemeProvider';
import { fetchLatestDataDate } from '../api/news';
import { fetchDimensionBrief, fetchInsights } from '../api/insight';
import { fetchCompetitorOverview } from '../api/competitor';
import { fetchAnalysisHomeOverview } from '../api/analysisHome';
import { fetchMaterials } from '../api/supplyChain';
import type { DimensionBrief, InsightListItem, InsightPage } from '../api/insight';
import type { CompetitorOverview } from '../api/competitor';
import type { HomeOverview } from '../api/analysisHome';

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

/** 分析中心首页聚合数据（态势总览，演示口径） */
const HOME_OVERVIEW: HomeOverview = {
  generatedAt: '2026-11-25 08:00',
  kpis: {
    competitorEvents: { count: 7, p1Count: 7, isDemo: false },
    policyUpdates: { count: 148, isDemo: false },
    marketSize: { value: 435.2, unit: 'GWh', yoyPct: 28.6, isDemo: true },
    projects: { count: 326, yoyPct: 12.4, isDemo: true },
    lithiumPrice: { value: 7.85, unit: '万元/吨', wowPct: 2.4, momPct: -3.6, isDemo: true },
  },
  outlook: {
    statDate: '2026-11-25',
    dimension: '市场规模与趋势',
    summary: '今日全球储能产业态势：中东非装机增速加快，AIDC 配储需求持续走高。',
    judgment: '机会扩大：中东非与 AIDC 需求共振，短期景气度上行，建议关注大储订单落地节奏。',
    keyInsights: ['中东非大储项目集中落地', '6.25MWh 大单占比提升'],
    generatedAt: '2026-11-25 07:30',
  },
  lithium: {
    unit: '万元/吨',
    history: [
      { date: '2026-11-06', value: 8.0 },
      { date: '2026-11-13', value: 7.665 },
      { date: '2026-11-20', value: 7.85 },
    ],
    forecasts: [
      { org: 'SMM', points: [{ date: '2026-12-01', value: 8.1 }, { date: '2027-01-01', value: 8.45 }] },
      { org: '广期所', points: [{ date: '2026-12-01', value: 8.05 }, { date: '2027-01-01', value: 8.15 }] },
    ],
  },
  forecastAccuracy: [
    { orgName: 'SMM', stance: '看涨', correctCount: 21, wrongCount: 4, accuracyPct: 84.0, evalPeriod: '近12个月', isDemo: true },
    { orgName: '广期所', stance: '看涨', correctCount: 19, wrongCount: 5, accuracyPct: 79.2, evalPeriod: '近12个月', isDemo: true },
    { orgName: '卓创', stance: '看跌', correctCount: 18, wrongCount: 6, accuracyPct: 75.0, evalPeriod: '近12个月', isDemo: true },
  ],
  policyChanges: [
    { insightId: 'p-1', title: '辽宁发布电网侧独立储能电站可靠容量补偿机制', summary: '2027 年按 370 元/kW·年执行。', region: '中国', eventDate: '2026-11-10', importance: 'P1' },
    { insightId: 'p-2', title: '山东发布新型储能参与电力市场细则', summary: null, region: '中国', eventDate: '2026-11-08', importance: 'P2' },
  ],
  supplyChainViews: [
    { insightId: 's-1', title: '碳酸锂价格企稳回升，电芯成本压力上行', summary: '多数机构预期短期（1 个月）价格在 7.8-8.5 万元/吨区间小幅震荡。', region: '全球', eventDate: '2026-11-18', importance: 'P2' },
    { insightId: 's-2', title: '上涨趋势增强有限', summary: '上涨趋势增强有限，库存水平处于中性，价格下行空间有限。', region: '全球', eventDate: '2026-11-16', importance: 'P3' },
    { insightId: 's-3', title: '关注新增产能释放', summary: '需关注南美新增产能释放及下游排产变化。', region: '全球', eventDate: '2026-11-14', importance: 'P3' },
  ],
  competitorMoves: [
    { id: 1, companyName: '宁德时代', eventType: '产品迭代', title: '宁德时代发布新一代 6.25MWh 储能系统', summary: '发布新一代 6.25MWh 储能系统，系统效率提升至 98.5%。', importance: 'P1', eventDate: '2026-11-18', isDemo: true },
    { id: 2, companyName: '阳光电源', eventType: '市场拓展', title: '阳光电源中标沙特 7.8GWh 独立储能项目', summary: '中东新增多个储能项目订单，强化本地化布局。', importance: 'P1', eventDate: '2026-11-20', isDemo: true },
    { id: 3, companyName: '比亚迪', eventType: '产能布局', title: '比亚迪常州储能产能基地启动建设', summary: '欧洲储能产能基地启动建设，预计 2026 年投产。', importance: 'P1', eventDate: '2026-11-15', isDemo: true },
  ],
  growthSignals: [
    {
      code: 'growth-mena',
      name: '中东非储能装机增速',
      latestPct: 40.5,
      points: [
        { date: '2026-09-01', pct: 33.5 },
        { date: '2026-10-01', pct: 36.8 },
        { date: '2026-11-01', pct: 40.5 },
      ],
    },
  ],
  projects: [
    { projectName: '沙特 Redstone 独立储能一期', country: '沙特', scenario: '电网侧', capacityMwh: 1500, stage: '已中标', attention: 986, eventDate: '2026-11-22', isDemo: true },
    { projectName: '德州 ERCOT AIDC 配套储能群项目', country: '美国', scenario: '数据中心', capacityMwh: 620, stage: '在建', attention: 715, eventDate: '2026-11-17', isDemo: true },
  ],
};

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
  aiModel: 'qwen4-max',
};

/** 竞品页聚合数据（industry 维度内嵌块，演示口径） */
const COMPETITOR_OVERVIEW: CompetitorOverview = {
  statYear: 2026,
  competitors: [
    {
      id: 1,
      name: '宁德时代',
      logoUrl: null,
      segments: ['大储', '工商储'],
      trackCount: 8,
      keyEventCount: 3,
      latestEventTitle: '宁德时代发布第五代储能电芯，循环寿命突破 15000 次',
      latestEventDate: '2026-11-18',
    },
  ],
  products: [
    {
      companyName: '宁德时代',
      productName: 'EnerC+',
      productType: '集装箱系统',
      segment: '大储',
      capacityValue: 6.25,
      capacityUnit: 'MWh',
      efficiencyPct: 98.6,
      techRoute: '液冷温控、构网型',
      safetyPlan: '全氟己酮+水消防双重灭火',
      sellingPoint: '5 年零衰减承诺',
      painPoint: '海外大储项目交付周期长、系统长期衰减难管控',
      isDemo: true,
    },
  ],
  markets: [
    {
      segment: '大储',
      totalInstallGwh: 112.4,
      shares: [
        { companyName: '宁德时代', marketSharePct: 24.8, isDemo: true },
        { companyName: '其他', marketSharePct: 36.1, isDemo: true },
      ],
      shipments: [
        { companyName: '宁德时代', shipmentGwh: 27.9, yoyPct: 33.1, isDemo: true },
      ],
    },
  ],
  events: [
    {
      id: 1,
      companyName: '宁德时代',
      eventType: '技术突破',
      eventCategory: null,
      segment: null,
      region: null,
      title: '宁德时代发布第五代储能电芯，循环寿命突破 15000 次',
      summary: '新一代大容量储能电芯宣称日历寿命 15 年。',
      importance: 'P1',
      eventDate: '2026-11-18',
      isDemo: true,
      newsId: null,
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
  // 竞品接口默认返回演示数据（industry 维度内嵌块，避免 undefined.then 报错）
  vi.mocked(fetchCompetitorOverview).mockResolvedValue(COMPETITOR_OVERVIEW);
  // 首页总览接口默认返回演示数据
  vi.mocked(fetchAnalysisHomeOverview).mockResolvedValue(HOME_OVERVIEW);
  // 原材料市场接口默认失败 → 首页供应链动态回退总览锂价序列
  vi.mocked(fetchMaterials).mockRejectedValue(new Error('跳过'));
});

describe('分析中心首页（全球储能产业态势总览）', () => {
  it('渲染 KPI 行与全部区块：真实统计与演示数据并带标注', async () => {
    renderAt('/analysis');

    // 页头与 KPI 关键数值（市场规模 GWh 口径 / 锂价元/吨口径）
    expect(await screen.findByText('全球储能产业态势总览')).toBeInTheDocument();
    expect(screen.getByTestId('home-kpis').textContent).toContain('435.2');
    expect(screen.getByTestId('home-kpis').textContent).toContain('148');
    expect(screen.getByTestId('home-kpis').textContent).toContain('78,500');
    // 各区块挂载
    expect(screen.getByTestId('home-outlook')).toBeInTheDocument();
    expect(screen.getByTestId('home-supply-chain')).toBeInTheDocument();
    expect(screen.getByTestId('home-forecast-accuracy')).toBeInTheDocument();
    expect(screen.getByTestId('home-policy')).toBeInTheDocument();
    expect(screen.getByTestId('home-competitor')).toBeInTheDocument();
    expect(screen.getByTestId('home-growth')).toBeInTheDocument();
    expect(screen.getByTestId('home-projects')).toBeInTheDocument();
    // 区块内容：AI 研判 / 政策关键变化 / 竞对异动 / 增长信号 / 重点机会
    expect(screen.getByText(/中东非装机增速加快/)).toBeInTheDocument();
    expect(screen.getByText('辽宁发布电网侧独立储能电站可靠容量补偿机制')).toBeInTheDocument();
    expect(screen.getAllByText(/6.25MWh 储能系统/).length).toBeGreaterThan(0);
    expect(screen.getByText('+40.5%')).toBeInTheDocument();
    expect(screen.getByText('沙特 Redstone 独立储能一期')).toBeInTheDocument();
    // 演示标注
    expect(screen.getAllByText('示例数据').length).toBeGreaterThan(0);
  });

  it('机构预测表现表展示看涨/看跌观点与准确率进度', async () => {
    renderAt('/analysis');

    expect((await screen.findAllByText('看涨')).length).toBeGreaterThan(0);
    expect(screen.getAllByText('看跌').length).toBeGreaterThan(0);
    expect(screen.getByText('21 / 4')).toBeInTheDocument();
    expect(screen.getAllByText('79.2%').length).toBeGreaterThan(0);
  });

  it('接口失败时显示错误空态', async () => {
    vi.mocked(fetchAnalysisHomeOverview).mockRejectedValue(new Error('网络异常'));
    renderAt('/analysis');

    expect(await screen.findByText('首页数据加载失败')).toBeInTheDocument();
  });

  it('AI 研判缺失与空列表时展示兜底提示', async () => {
    vi.mocked(fetchAnalysisHomeOverview).mockResolvedValue({
      ...HOME_OVERVIEW,
      outlook: null,
      policyChanges: [],
      supplyChainViews: [],
      competitorMoves: [],
      lithium: { unit: '万元/吨', history: [], forecasts: [] },
      projects: [],
    });
    renderAt('/analysis');

    expect(await screen.findByText(/暂无 AI 产业态势研判/)).toBeInTheDocument();
    expect(screen.getByText('暂无政策关键变化情报。')).toBeInTheDocument();
    expect(screen.getByText('暂无原材料市场价格数据。')).toBeInTheDocument();
    expect(screen.getByText('暂无 P1 级竞对异动。')).toBeInTheDocument();
  });
});

describe('维度子页（每日综述 + 事件情报）', () => {
  it('渲染每日综述与本维度事件情报卡片，点击卡片进详情', async () => {
    vi.mocked(fetchDimensionBrief).mockResolvedValue(POLICY_BRIEF);
    vi.mocked(fetchInsights).mockResolvedValue(INSIGHT_PAGE);
    renderAt('/analysis/policy');

    expect(await screen.findByText('每日分析')).toBeInTheDocument();
    expect(await screen.findByText(POLICY_BRIEF.content)).toBeInTheDocument();
    // 政策维度事件卡片（i-1）
    expect(await screen.findByText('事件情报 · 1 条')).toBeInTheDocument();
    expect(screen.getByText('辽宁发布电网侧独立储能电站可靠容量补偿机制')).toBeInTheDocument();

    await userEvent.click(screen.getByText('辽宁发布电网侧独立储能电站可靠容量补偿机制'));
    await waitFor(() => expect(screen.getByText('DETAIL_PAGE')).toBeInTheDocument());
  });

  it('综述未生成时展示占位说明，事件情报仍展示', async () => {
    vi.mocked(fetchDimensionBrief).mockRejectedValue(new Error('404'));
    vi.mocked(fetchInsights).mockResolvedValue(INSIGHT_PAGE);
    renderAt('/analysis/policy');

    expect(await screen.findByText('事件情报 · 1 条')).toBeInTheDocument();
    expect(screen.getByText('辽宁发布电网侧独立储能电站可靠容量补偿机制')).toBeInTheDocument();
    expect(screen.getByText(/分析尚未生成/)).toBeInTheDocument();
  });

  it('industry 维度渲染竞品页：竞对卡/竞争格局/产品对标/竞对动态', async () => {
    vi.mocked(fetchDimensionBrief).mockRejectedValue(new Error('404'));
    vi.mocked(fetchInsights).mockResolvedValue(INSIGHT_PAGE);
    vi.mocked(fetchCompetitorOverview).mockResolvedValue(COMPETITOR_OVERVIEW);
    renderAt('/analysis/industry');

    // 竞对卡（跟踪条数 + 重点动态数）与动态示例数据标注（含演示口径时显示"含示例数据"）
    expect(await screen.findByTestId('competitor-cards')).toBeInTheDocument();
    expect(screen.getByText(/本期跟踪/)).toBeInTheDocument();
    expect(screen.getAllByText('含示例数据').length).toBeGreaterThan(0);
    // 竞争格局（左图）/ 产品对标（右文）分区
    expect(screen.getByTestId('competitor-landscape')).toBeInTheDocument();
    expect(screen.getByTestId('competitor-products')).toBeInTheDocument();
    // 动态仅作为竞对卡要点呈现（无独立动态列表）
    expect(screen.getAllByText(/宁德时代发布第五代储能电芯/).length).toBeGreaterThan(0);
    expect(screen.queryByTestId('competitor-events')).not.toBeInTheDocument();
    // industry 维度由竞品页独占：不再渲染每日分析/事件情报区块
    expect(screen.queryByText('每日分析')).not.toBeInTheDocument();
    expect(screen.queryByText(/事件情报 · /)).not.toBeInTheDocument();
  });

  it('维度无事件时展示空态说明', async () => {
    vi.mocked(fetchDimensionBrief).mockRejectedValue(new Error('404'));
    vi.mocked(fetchInsights).mockResolvedValue(INSIGHT_PAGE);
    renderAt('/analysis/market');

    expect(await screen.findByText(/暂无事件情报/)).toBeInTheDocument();
  });
});
