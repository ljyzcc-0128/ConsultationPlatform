import { api } from './client';
import type { DimensionLabel } from '../constants/analysis';

/** 月度趋势点（后端 cp_news_analysis × cp_news 按月聚合） */
export interface TrendPoint {
  month: string; // YYYY-MM
  dimension: string;
  count: number;
}

/** 高重要性 Top 资讯行（点击跳资讯中心） */
export interface TopNewsItem {
  articleId: string;
  title: string;
  summary: string | null;
  sourceName: string | null;
  publishDate: string | null;
  region: string | null;
  importanceScore: number | null;
}

/** 分析中心总览（GET /api/v1/analysis/overview） */
export interface AnalysisOverview {
  total: number;
  avgScore: number;
  highImpactCount: number;
  latestPublishDate: string | null;
  dimensionCounts: Record<string, number>;
  regionCounts: Record<string, number>;
  monthly: TrendPoint[];
  topNews: TopNewsItem[];
}

/** 维度当日 AI 综述（每日定时任务生成，null=未生成/失败/当日无新闻 → 前端回退静态文案） */
export interface DailyBrief {
  date: string;
  summary: string;
  keyInsights: string[];
  focusItems: string[];
  newsCount: number;
  generatedAt: string | null;
  aiModel: string | null;
}

/** 单维度看板统计（GET /api/v1/analysis/dimension/{dimension}） */
export interface DimensionDetail {
  dimension: string;
  total: number;
  highImpactCount: number;
  regionCount: number;
  avgScore: number;
  regionCounts: Record<string, number>;
  monthly: TrendPoint[];
  topNews: TopNewsItem[];
  dailyBrief: DailyBrief | null;
}

export function fetchAnalysisOverview(): Promise<AnalysisOverview> {
  return api.get('/v1/analysis/overview');
}

export function fetchDimensionDetail(dimension: DimensionLabel): Promise<DimensionDetail> {
  return api.get(`/v1/analysis/dimension/${encodeURIComponent(dimension)}`);
}
