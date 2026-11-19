/**
 * 分析中心与资讯中心共享的统计口径常量。
 * 与后端 AI v2 写库值（cp_news_analysis.region/dimension）严格一致，
 * 两侧标签来自同一处定义，避免联动跳转筛选失效。
 */

/** 四大分析维度（后端 AnalysisQueryService.DIMENSIONS 同值） */
export const DIMENSION_LABELS = [
  '政策与合规',
  '市场规模与趋势',
  '行业与竞品',
  '项目与机会',
] as const;
export type DimensionLabel = (typeof DIMENSION_LABELS)[number];

/** 六大区域 */
export const REGION_LABELS = ['中东', '拉美', '北美', '欧洲', '中国', '亚太'] as const;
export type RegionLabel = (typeof REGION_LABELS)[number];

/** 维度路由 key（/analysis/:tab）↔ 维度标签 */
export const DIMENSION_KEY_TO_LABEL: Record<string, DimensionLabel> = {
  policy: '政策与合规',
  market: '市场规模与趋势',
  industry: '行业与竞品',
  project: '项目与机会',
};

/** 高影响力门槛（评分 ≥ 70） */
export const HIGH_IMPACT_THRESHOLD = 70;

/** 四维度图表配色（趋势堆叠 / 维度占比） */
export const DIMENSION_COLORS: Record<string, string> = {
  政策与合规: '#2f6bff',
  市场规模与趋势: '#16a34a',
  行业与竞品: '#d97706',
  项目与机会: '#7c5cd6',
};
