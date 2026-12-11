import { api } from './client';

/**
 * 市场规模与趋势页（分析中心 /analysis/market）API。
 * 数据源 cp_competitor_event（信源事件容量聚合，is_demo=0）/ cp_product_spec /
 * cp_analysis_daily / cp_industry_insight，服务端一次聚合返回
 * （GET /api/v1/analysis/market/overview）。
 */

/** 生效的时间窗口 */
export interface MarketRange {
  code: string;
  label: string;
  dateFrom: string | null;
  dateTo: string | null;
}

/** 核心指标卡（value 为服务端预格式化文本） */
export interface MarketKpi {
  key: string;
  label: string;
  value: string;
  unit: string;
  sub: string;
}

/** 事件类型容量占比条目 */
export interface MarketCategory {
  category: string;
  mwh: number;
  cnt: number;
  sharePct: number;
}

/** 区域排行条目（region 为归一后区域/国家名） */
export interface MarketRegion {
  region: string;
  mwh: number;
  cnt: number;
  sharePct: number;
}

/** 细分容量条目 */
export interface MarketSegment {
  segment: string;
  mwh: number;
  cnt: number;
  sharePct: number;
}

/** 市场结构矩阵条目（事件类型 × 细分） */
export interface MarketStructure {
  category: string;
  segment: string;
  mwh: number;
}

/** 产品容量段条目 */
export interface MarketProduct {
  companyName: string;
  productName: string;
  productType: string | null;
  segment: string | null;
  capacityValue: number | null;
  capacityUnit: string | null;
}

/** 月度趋势条目 */
export interface MarketTrend {
  month: string;
  mwh: number;
  cnt: number;
}

/** 全球新增装机趋势条目（cp_market_metric 真实年度序列） */
export interface MarketInstalledPoint {
  /** 年度 YYYY */
  period: string;
  value: number;
  unit: string;
  /** 同比增长（%）；首期无基准为 null */
  yoyPct: number | null;
  /** true 为预测基线值（forecast_gwh） */
  forecast: boolean;
}

/** 市场观察条目 */
export interface MarketObservation {
  source: 'daily' | 'insight';
  dimension: string | null;
  title: string | null;
  summary: string | null;
  judgment: string | null;
  date: string | null;
  importance: string | null;
}

/** 预测条目（AI 分析产出的单项预测） */
export interface ForecastItem {
  /** 预测指标名 */
  metric: string;
  /** 方向：上行/下行/持平 */
  direction: string;
  /** 预测点值（未给出时为 null） */
  point: number | null;
  /** 量纲（如 GWh） */
  unit: string;
  /** 预测区间 [下限, 上限]；未给出时为 null */
  range: number[] | null;
  /** 0-1 置信度；未给出时为 null */
  confidence: number | null;
  /** 预测依据 */
  basis: string;
}

/** 预测情景（乐观/中性/悲观等） */
export interface Scenario {
  name: string;
  desc: string;
  /** 触发条件 */
  trigger: string;
}

/** 预测（预测视野 + 条目 + 情景） */
export interface Forecast {
  /** 预测视野，如「未来 3 个月」 */
  horizon: string;
  items: ForecastItem[];
  scenarios: Scenario[];
}

/** 口径标注（key=KPI/图表字段键，text=口径说明） */
export interface Annotation {
  key: string;
  text: string;
}

/** AI 分析与预测（服务端生成；未生成时整体为 null，页面回退静态洞察） */
export interface AnalysisInsight {
  /** 卡片键 */
  cardKey: string;
  /** 卡片标题（一句话结论） */
  headline: string;
  /** 核心研判（一句话方向性结论） */
  judgment: string;
  /** 分析正文（120-300 字） */
  analysis: string;
  /** 同名预测结构（可能为 null） */
  forecast: Forecast | null;
  /** 驱动因素 */
  drivers: string[];
  /** 风险提示 */
  risks: string[];
  /** 建议动作 */
  actions: string[];
  /** 口径标注 */
  annotations: Annotation[];
  /** 生成模型（溯源） */
  aiModel: string;
  /** 生成时间（ISO 字符串）；未生成时为 null */
  generatedAt: string | null;
}

/** 市场规模与趋势聚合数据 */
export interface MarketOverview {
  isDemo: boolean;
  range: MarketRange;
  kpis: MarketKpi[];
  categories: MarketCategory[];
  regions: MarketRegion[];
  segments: MarketSegment[];
  structures: MarketStructure[];
  products: MarketProduct[];
  trend: MarketTrend[];
  /** 全球新增装机年度序列（cp_market_metric 真实值 + 预测基线；无数据为空数组） */
  installedTrend: MarketInstalledPoint[];
  insights: string[];
  observations: MarketObservation[];
  /** AI 市场趋势研判（未生成时为 null，页面回退静态洞察） */
  analysis: AnalysisInsight | null;
  /** 市场规模预测（取自 analysis.forecast；未生成时为 null） */
  forecast: Forecast | null;
  /** KPI 口径标注（可能为空数组） */
  kpiAnnotations: Annotation[];
}

/**
 * 市场规模与趋势聚合数据。
 * @param region  区域筛选（归一后区域名；缺省=全部）
 * @param segment 细分筛选（大储/工商储/户储；缺省=全部）
 * @param range   时间窗口（30d/90d/365d/all；缺省=90d）
 */
export function fetchMarketOverview(
  region?: string,
  segment?: string,
  range?: string,
): Promise<MarketOverview> {
  const params: Record<string, string> = {};
  if (region) params.region = region;
  if (segment) params.segment = segment;
  if (range) params.range = range;
  return api.get('/v1/analysis/market/overview', {
    params: Object.keys(params).length ? params : undefined,
  });
}
