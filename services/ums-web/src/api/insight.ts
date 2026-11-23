import { api } from './client';

/**
 * BESS 行业情报（事件级 Insight，AI 实质性分析）API。
 * 数据源 cp_industry_insight，规范 A–I 模块结构化输出；无 mock，全部真实接口。
 */

/** C 关键内容条目 */
export interface InsightKeyDetail {
  item: string;
  detail: string;
}

/** E 核心数据（KeyMetric） */
export interface InsightKeyMetric {
  metricName: string;
  value: string | null;
  valueMin: string | null;
  valueMax: string | null;
  comparator: string | null;
  unit: string | null;
  currency: string | null;
  metricDefinition: string | null;
  scope: string | null;
  period: string | null;
  conditions: string | null;
  dataType: string | null;
  formula: string | null;
  inputFactIds: string | null;
  assumptions: string | null;
  verificationStatus: string | null;
}

/** F BESS 影响（Implication） */
export interface InsightImplication {
  dimension: string | null;
  applicationScenario: string | null;
  analysis: string | null;
  supportingFactIds: string | null;
  mechanism: string | null;
  impactDirection: string | null;
  impactCertainty: string | null;
  assumptions: string | null;
  limitations: string | null;
}

/** G 政策演进节点 */
export interface InsightEvolution {
  date: string | null;
  event: string | null;
}

/** I 信息来源（Source） */
export interface InsightSource {
  sourceId: string | null;
  publisher: string | null;
  title: string | null;
  url: string | null;
  publicationDate: string | null;
  documentNumber: string | null;
  language: string | null;
  sourceType: string | null;
  supportingFacts: string | null;
}

/** 原子事实（证据追溯） */
export interface InsightAtomicFact {
  factId: string | null;
  claim: string | null;
  actor: string | null;
  scope: string | null;
  conditions: string | null;
  factType: string | null;
  criticality: string | null;
  evidenceLocations: string | null;
  verificationStatus: string | null;
}

/** 情报列表行（GET /api/v1/insights） */
export interface InsightListItem {
  insightId: string;
  title: string;
  region: string | null;
  country: string | null;
  category: string | null;
  eventDate: string | null;
  policyStatus: string | null;
  projectStatus: string | null;
  relevance: string | null;
  importance: string | null;
  noveltyLevel: string | null;
  publishStatus: string | null;
  summary: string | null;
  analysisAsOf: string | null;
}

export interface InsightPage {
  page: number;
  size: number;
  total: number;
  items: InsightListItem[];
}

/** 情报详情（A–I 模块全量，GET /api/v1/insights/{id}） */
export interface InsightDetail extends InsightListItem {
  newsId: string;
  /** 主来源资讯 ID（查看来源资讯原文的跳转目标；事件级归并后按信源可信度排级选择） */
  primarySourceNewsId: string;
  originalTitle: string | null;
  market: string | null;
  subcategories: string[];
  publicationDate: string | null;
  applicationScenarios: string[];
  keyDetails: InsightKeyDetail[];
  changes: string | null;
  keyMetrics: InsightKeyMetric[];
  bessImplications: InsightImplication[];
  policyEvolution: InsightEvolution[];
  openIssues: string[];
  sources: InsightSource[];
  atomicFacts: InsightAtomicFact[];
  reviewReasons: string[];
  aiModel: string | null;
}

/** 情报总览统计（GET /api/v1/insights/stats，分析中心首页 dashboard） */
export interface InsightStats {
  total: number;
  readyCount: number;
  countryCount: number;
  byImportance: Record<string, number>;
  byPolicyStatus: Record<string, number>;
  byCategory: Record<string, number>;
  byRegion: Record<string, number>;
  byPublishStatus: Record<string, number>;
  monthly: { month: string; count: number }[];
  latest: InsightListItem[];
}

export interface InsightListParams {
  page?: number;
  size?: number;
  importance?: string;
  region?: string;
  category?: string;
  policyStatus?: string;
  publishStatus?: string;
  q?: string;
  /** 事件日期过滤（yyyy-MM-dd），分析中心默认传当日；不传=全部日期 */
  date?: string;
}

export function fetchInsights(params: InsightListParams = {}): Promise<InsightPage> {
  return api.get('/v1/insights', { params });
}

export function fetchInsightStats(): Promise<InsightStats> {
  return api.get('/v1/insights/stats');
}

export function fetchInsightDetail(insightId: string): Promise<InsightDetail> {
  return api.get(`/v1/insights/${encodeURIComponent(insightId)}`);
}

/** 四维度每日综述（v2.0 文档 5.2，维度子页顶部展示） */
export interface DimensionBrief {
  id: number;
  dimension: string;
  briefDate: string;
  content: string;
  eventCount: number;
  p1Count: number;
  p2Count: number;
  p3Count: number;
  sourceInsights: string | null;
  aiModel: string | null;
}

/** 某维度每日分析（date=yyyy-MM-dd 查指定日期，缺省=最新一篇；404=暂无分析） */
export function fetchDimensionBrief(dimension: string, date?: string): Promise<DimensionBrief> {
  return api.get('/v1/insights/dimension-briefs', {
    params: date ? { dimension, date } : { dimension },
  });
}
