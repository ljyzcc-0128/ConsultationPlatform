import { api } from './client';

/** AI 分析字段（cp_news_analysis v2，未加工的资讯为 null） */
export interface NewsAnalysis {
  region: string | null;
  dimension: string | null;
  coreViews: string[] | null;
  impact: string | null;
  opportunity: string | null;
  /** 政策要点（AI v3）：一句话概括政策/事件核心要点 */
  policyPoints: string | null;
  /** 行业影响（AI v3）：对行业格局的影响 */
  industryImpact: string | null;
  /** 企业建议（AI v3）：企业可采取的行动建议 */
  companySuggestions: string | null;
  importanceScore: number | null;
}

/** 资讯列表项（窄表，不含正文；region/dimension/importanceScore 为 AI 字段） */
export interface NewsItem {
  articleId: string;
  sourceId: string;
  sourceName: string | null;
  title: string;
  originalUrl: string | null;
  publishDate: string | null;
  publishTime: string | null;
  author: string | null;
  language: string | null;
  category: string[] | null;
  summary: string | null;
  duplicateGroupId: string | null;
  region: string | null;
  dimension: string | null;
  importanceScore: number | null;
}

/** 资讯详情：列表项全部字段 + 正文 + AI 分析 */
export interface NewsDetail extends NewsItem {
  body: string | null;
  analysis: NewsAnalysis | null;
}

/** 游标分页响应（无总数，用 hasMore 判断） */
export interface NewsPage {
  items: NewsItem[];
  nextCursor: string | null;
  hasMore: boolean;
}

export interface NewsQuery {
  limit?: number;
  cursor?: string;
  q?: string;
  region?: string;
  dimension?: string;
  /** 发布日期（单日筛选，后端 dateFrom=dateTo=该日） */
  date?: string;
}

/** 资讯时间线（服务端筛选：关键词 / 日期 / 区域 / 维度 + 游标分页） */
export function fetchNews(params: NewsQuery): Promise<NewsPage> {
  const search = new URLSearchParams();
  if (params.limit) search.set('limit', String(params.limit));
  if (params.cursor) search.set('cursor', params.cursor);
  if (params.q) search.set('q', params.q);
  if (params.date) {
    search.set('dateFrom', params.date);
    search.set('dateTo', params.date);
  }
  if (params.region) search.set('region', params.region);
  if (params.dimension) search.set('dimension', params.dimension);
  const qs = search.toString();
  return api.get(`/v1/contents${qs ? `?${qs}` : ''}`);
}

/** 资讯详情（含正文与 AI 分析）；不存在返回 null */
export async function fetchNewsDetail(articleId: string): Promise<NewsDetail | null> {
  try {
    return await api.get(`/v1/contents/${encodeURIComponent(articleId)}`);
  } catch (e) {
    if (isNotFound(e)) return null;
    throw e;
  }
}

/**
 * 最新数据日（库内 MAX(publish_date)，后端 60s 缓存）；null=暂无数据。
 * 资讯中心 / 分析中心"默认日期"的口径来源：采集资讯发布时间通常为前一天，
 * 默认筛选日期应取该值而非客户端当天，否则首屏恒为空。
 * 失败时由调用方回退客户端当天。
 */
export async function fetchLatestDataDate(): Promise<string | null> {
  // 声明返回类型让 TS 上下文推断 R（响应拦截器已脱壳，实际返回 body 而非 AxiosResponse）
  const d: { date: string | null } | undefined = await api.get('/v1/contents/latest-data-date');
  return d?.date ?? null;
}

function isNotFound(e: unknown): boolean {
  return (
    typeof e === 'object' &&
    e !== null &&
    'response' in e &&
    (e as { response?: { status?: number } }).response?.status === 404
  );
}
