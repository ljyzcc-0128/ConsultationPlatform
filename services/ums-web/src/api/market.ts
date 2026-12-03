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
  insights: string[];
  observations: MarketObservation[];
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
