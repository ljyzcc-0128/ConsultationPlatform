import { api } from './client';

/**
 * 分析中心·首页（全球储能产业态势总览）API。
 * 数据源 GET /api/v1/analysis/home/overview：KPI 行 / AI 产业态势研判 /
 * 供应链锂价图 / 机构预测表现 / 政策关键变化 / 核心竞对异动 /
 * 增长信号 / 重点项目机会，服务端一次聚合返回。
 * 真实口径（竞对计数/政策计数/AI 综述/政策变化/竞对异动）与
 * 演示口径（锂价/预测表现/增长信号/项目机会）并存，isDemo 区分标注。
 */

/** KPI 行（五张卡） */
export interface HomeKpis {
  /** 重要竞对动态（近 30 天，真实统计） */
  competitorEvents: { count: number; p1Count: number; isDemo: boolean };
  /** 重要政策更新（近 30 天，真实统计） */
  policyUpdates: { count: number; isDemo: boolean };
  /** 市场规模（演示常量 + 同比，2026E GWh 口径） */
  marketSize: { value: number; unit: string; yoyPct: number | null; isDemo: boolean };
  /** 项目机会数（cp_project count + 同比，演示） */
  projects: { count: number; yoyPct: number | null; isDemo: boolean };
  /** 碳酸锂均价（最新值 + 周环比/月环比） */
  lithiumPrice: {
    value: number | null;
    unit: string;
    wowPct: number | null;
    momPct: number | null;
    isDemo: boolean;
  };
}

/** 产业态势研判（cp_analysis_daily 最新每日综述，真实管道） */
export interface HomeOutlook {
  statDate: string | null;
  dimension: string | null;
  summary: string;
  /** 态势判断（方向性结论，前端提取方向词做标签） */
  judgment: string | null;
  keyInsights: string[];
  generatedAt: string | null;
}

/** 价格点 */
export interface PricePoint {
  date: string;
  value: number;
}

/** 碳酸锂价格（历史线 + 机构预测虚线，预测区间阴影由前端按多机构值计算） */
export interface HomeLithium {
  unit: string;
  history: PricePoint[];
  forecasts: { org: string; points: PricePoint[] }[];
}

/** 机构预测表现表行（近 12 个月，30 日价格涨跌方向预测） */
export interface ForecastAccuracyItem {
  orgName: string;
  /** 最新观点：看涨/看跌 */
  stance: string;
  correctCount: number;
  wrongCount: number;
  /** 历史准确率（%） */
  accuracyPct: number | null;
  evalPeriod: string | null;
  isDemo: boolean;
}

/** 情报条目（政策关键变化 / 供应链 AI 观点，真实数据） */
export interface HomeInsightItem {
  insightId: string;
  title: string;
  summary: string | null;
  region: string | null;
  eventDate: string | null;
  importance: string | null;
}

/** 核心竞对异动条目（P1 动态，真实数据） */
export interface CompetitorMoveItem {
  id: number;
  companyName: string;
  eventType: string;
  title: string;
  /** 动态摘要（列表行展示，缺省回退标题） */
  summary: string | null;
  importance: string;
  eventDate: string | null;
  isDemo: boolean;
}

/** 关键增长信号迷你卡 */
export interface GrowthSignal {
  code: string;
  name: string;
  latestPct: number | null;
  points: { date: string; pct: number }[];
}

/** 重点机会表行 */
export interface ProjectItem {
  projectName: string;
  country: string | null;
  scenario: string | null;
  capacityMwh: number | null;
  stage: string | null;
  attention: number;
  eventDate: string | null;
  isDemo: boolean;
}

/** 首页聚合数据 */
export interface HomeOverview {
  generatedAt: string;
  kpis: HomeKpis;
  outlook: HomeOutlook | null;
  lithium: HomeLithium;
  forecastAccuracy: ForecastAccuracyItem[];
  policyChanges: HomeInsightItem[];
  supplyChainViews: HomeInsightItem[];
  competitorMoves: CompetitorMoveItem[];
  growthSignals: GrowthSignal[];
  projects: ProjectItem[];
}

export function fetchAnalysisHomeOverview(): Promise<HomeOverview> {
  return api.get('/v1/analysis/home/overview');
}

/* ===================== 完整研判页（GET /v1/analysis/daily-brief） ===================== */

/** 单个维度的每日 AI 研判（cp_analysis_daily 行） */
export interface DailyBriefItem {
  dimension: string;
  /** 维度导语（AI 生成综述全文） */
  summary: string;
  /** 态势判断（方向性结论+依据，分析师式结论） */
  judgment: string | null;
  /** 关键洞察（3-5 条） */
  keyInsights: string[] | null;
  /** 重点关注项（3-4 条） */
  focusItems: string[] | null;
  /** 行动建议（3-4 条下一步动作与方向） */
  actions: string[] | null;
  /** 生成时该维度当日资讯条数（可信度锚点） */
  newsCount: number | null;
  /** SUCCESS/FAILED */
  status: 'SUCCESS' | 'FAILED' | string;
  /** 失败原因（FAILED 时展示） */
  errorSummary: string | null;
  /** 生成模型（溯源） */
  aiModel: string | null;
  /** 最近一次成功生成时间 */
  generatedAt: string | null;
}

/** 完整研判页聚合数据：某日全维度研判 + 可回溯日期 */
export interface DailyBriefData {
  statDate: string | null;
  briefs: DailyBriefItem[];
  availableDates: string[];
}

/** 完整研判（date 缺省=最新有数据的日期） */
export function fetchDailyBrief(date?: string): Promise<DailyBriefData> {
  return api.get('/v1/analysis/daily-brief', { params: date ? { date } : {} });
}
