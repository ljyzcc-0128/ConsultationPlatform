import { api } from './client';
// AI 分析与预测结构与市场页一致（同源后端 record），复用类型定义避免重复维护
import type { AnalysisInsight } from './market';
// 再导出，供页面直接从本模块引用
export type { AnalysisInsight };

/**
 * 竞品页（分析中心·行业与竞品维度）API。
 * 数据源 cp_competitor / cp_competitor_event / cp_shipment_stat / cp_product_spec，
 * 服务端一次聚合返回（GET /api/v1/analysis/competitor/overview）。
 */

/** 核心竞对情报卡 */
export interface CompetitorCard {
  id: number;
  name: string;
  logoUrl: string | null;
  /** 覆盖细分市场（大储/工商储/户储） */
  segments: string[];
  /** 本期跟踪动态条数 */
  trackCount: number;
  /** 重点动态数（P1） */
  keyEventCount: number;
  /** 最新动态标题 */
  latestEventTitle: string | null;
  /** 最新动态日期 */
  latestEventDate: string | null;
}

/** 市场份额条目（饼图） */
export interface ShareItem {
  companyName: string;
  marketSharePct: number;
  isDemo: boolean;
}

/** 出货量条目（柱图 + 同比折线） */
export interface ShipmentItem {
  companyName: string;
  shipmentGwh: number;
  yoyPct: number | null;
  isDemo: boolean;
}

/** 产品对标条目（表格行） */
export interface ProductItem {
  companyName: string;
  productName: string;
  /** 产品类型（产品形态：集装箱系统/一体柜等），与细分市场正交 */
  productType: string | null;
  segment: string;
  capacityValue: number | null;
  capacityUnit: string | null;
  efficiencyPct: number | null;
  /** 报价单价（元/Wh，仅资讯明确提及单价时抽取，未提及为 null） */
  pricePerWh: number | null;
  /** 价格口径说明（直流侧/交流侧、系统集成/电芯、含税等） */
  priceNote: string | null;
  techRoute: string | null;
  safetyPlan: string | null;
  sellingPoint: string | null;
  /** 解决痛点（对标分析·深化对标内容） */
  painPoint: string | null;
  /** 整体解决方案（系统级方案/交付模式/集成范围等，深挖自资讯正文） */
  overallSolution: string | null;
  /** 价值定位（目标市场/客户群与差异化价值主张） */
  valuePositioning: string | null;
  isDemo: boolean;
}

/** 竞对动态条目（仅供竞对卡最新动态要点使用） */
export interface CompetitorEventItem {
  id: number;
  companyName: string;
  eventType: string;
  /** AI 抽取六类原类目（签约/订单/出货/新品/扩产/中标），演示数据为 null */
  eventCategory: string | null;
  /** AI 细分归类（大储/工商储/户储），演示数据为 null */
  segment: string | null;
  /** 事件区域（AI 抽取，演示数据为 null） */
  region: string | null;
  title: string;
  summary: string | null;
  importance: string;
  eventDate: string | null;
  isDemo: boolean;
  /** 关联资讯原文 id（AI 抽取溯源，可点击跳转资讯详情），演示数据为 null */
  newsId: string | null;
}

/** 分细分市场统计（竞争格局概览细分 Tab 图表数据） */
export interface SegmentMarket {
  /** 细分名（大储/工商储/户储，与页内 Tab 值一致） */
  segment: string;
  /** 该细分装机合计（GWh，合计行；无区域数据时取全球口径） */
  totalInstallGwh: number;
  shares: ShareItem[];
  shipments: ShipmentItem[];
}

/** 竞品页聚合数据 */
export interface CompetitorOverview {
  statYear: number;
  competitors: CompetitorCard[];
  /** 分细分市场统计数据（大储/工商储/户储；无数据的细分不返回） */
  markets: SegmentMarket[];
  products: ProductItem[];
  /** 竞对动态（仅供核心竞对情报卡的最新动态要点使用，页面无独立动态列表） */
  events: CompetitorEventItem[];
  /** AI 竞争格局研判（未生成时为 null，页面回退静态格局说明） */
  landscape: AnalysisInsight | null;
}

/**
 * 竞品页聚合数据。
 * @param region 区域口径（如"欧洲"/"澳洲"）；缺省或"全球"时取全球口径
 * @param range  时间窗口（1d/7d/30d/90d）；仅约束事件类模块（份额容量/竞对卡/动态），
 *               产品对标为静态口径不受影响
 */
export function fetchCompetitorOverview(region?: string, range?: string): Promise<CompetitorOverview> {
  const params: Record<string, string> = {};
  if (region && region !== '全球') params.region = region;
  if (range) params.range = range;
  return api.get('/v1/analysis/competitor/overview', {
    params: Object.keys(params).length ? params : undefined,
  });
}
