import { api } from './client';

/**
 * 供应链看板 API（对应后端 SupplyChainController，接口文档第五节）。
 * 四个区块各自独立端点，便于前端按需加载与独立缓存。
 */

/** 指标时序数据点 */
export interface IndicatorPoint {
  date: string; // YYYY-MM-DD
  value: number;
}

/** 一条主体明细：市场名 + 最新价 + 对应日期（同指标多市场，如卓创华东各省市） */
export interface SubjectPoint {
  subject: string;
  value: number;
  date: string;
}

/** 一个交易日下各市场的价格快照（最新 7 个交易日，日期升序） */
export interface SubjectDay {
  date: string;
  points: SubjectPoint[];
}

/** 原材料市场指标序列（SC-001） */
export interface IndicatorSeries {
  code: string;
  name: string;
  unit: string;
  /** 数据口径（如 SMM / 内部采购系统），用于图表上方徽标 */
  dataScope: string | null;
  sourceName: string | null;
  latestValue: number | null;
  /** 环比涨跌（%），null=无法计算 */
  momChange: number | null;
  /** 指标分组（锂电原料 / 大宗金属 / 钢材 / 工业气体…）；后端未提供时前端按名称关键词归类 */
  category?: string | null;
  /** 更新频率（周度 / 月度 / 每日…）；后端未提供时前端按来源渠道推断 */
  frequency?: string | null;
  /** 周环比（%），null=无法计算 */
  weeklyChange?: number | null;
  /** 近 30 天时序 */
  points: IndicatorPoint[];
  /** 明细主体最新值；无细分指标为空列表 */
  subjects: SubjectPoint[];
  /** 多市场按日趋势（最新 7 个交易日） */
  subjectTrend: SubjectDay[];
}

/** 库存组合图序列项（type: bar | line） */
export interface InventorySeries {
  name: string;
  type: 'bar' | 'line';
  unit: string;
  dataScope: string | null;
  sourceName: string | null;
  data: (number | null)[];
  /** 堆叠组：同组柱状堆叠展示（如库存环节细分）；null=独立柱 */
  stack?: string | null;
}

/** 供需与库存区块（SC-002）：months 为共享月份标签 */
export interface InventoryBlock {
  months: string[];
  series: InventorySeries[];
}

/* ---------------- SC-004 供应商档案 ----------------
 * 数据规划来自天眼查 API（接口编号见注释），后端按频率拉取后落库；
 * 前端只读库内快照，页面一次展示一个供应商的完整档案，支持搜索切换。
 */

/** 供应商列表项（搜索下拉用） */
export interface SupplierListItem {
  id: number;
  name: string;
  creditCode: string;
  legalRep: string;
  /** 经营状态（存续 / 在业 等） */
  status: string;
  /** 是否上市（上市才有财报区块） */
  listed: boolean;
  /** 综合风险分（0-100，越高风险越大） */
  riskScore: number;
}

/** 法律诉讼（API 1002 司法风险 · 周度） */
export interface LawsuitItem {
  caseNo: string;
  /** 案件身份（被告 / 原告 / 被执行 等） */
  caseRole: string;
  cause: string;
  court: string;
  date: string;
  /** 涉案金额，null=未披露 */
  amount: string | null;
}

/** 失信被执行人（API 1002 · 周度） */
export interface DishonestItem {
  caseNo: string;
  court: string;
  date: string;
  /** 履行情况 */
  performance: string;
}

/** 被执行人（API 1002 · 周度） */
export interface ExecutedItem {
  caseNo: string;
  court: string;
  date: string;
  amount: string | null;
}

/** 司法风险汇总（API 1002 · 周度） */
export interface JudicialRisk {
  lawsuitCount: number;
  dishonestCount: number;
  executedCount: number;
  lawsuits: LawsuitItem[];
  dishonest: DishonestItem[];
  executed: ExecutedItem[];
}

/** 穿透股东（API 455 股权穿透图 · 月度，向上穿透） */
export interface ShareholderItem {
  name: string;
  /** 持股比例（%） */
  ratio: number;
  /** 股东类型（法人 / 自然人） */
  type: string;
  /** 穿透层级（1=直接股东） */
  depth: number;
}

/** 对外投资（API 455 · 月度，向下穿透） */
export interface InvestmentItem {
  name: string;
  /** 持股比例（%） */
  ratio: number;
  /** 认缴出资金额 */
  capital: string;
  /** 经营状态 */
  status: string;
}

/** 股权穿透（API 455 · 月度） */
export interface EquityStructure {
  shareholders: ShareholderItem[];
  investments: InvestmentItem[];
}

/** 企业信用报告专业版（API 1035 · 月度）：工商基础档案 + 风险摘要 */
export interface CreditReport {
  /** 报告基准日 */
  reportDate: string;
  registeredCapital: string;
  foundedDate: string;
  employeeCount: number | null;
  businessScope: string;
  registeredAddress: string;
  /** 综合信用摘要（人工/AI 提炼的一两句风险结论） */
  summary: string;
}

/** 通用财报表：periods 为报告期列，rows 为科目行（null=未披露） */
export interface FinTable {
  periods: string[];
  rows: { item: string; data: (number | null)[] }[];
}

/** 上市公司财务简析 */
export interface FinancialOverview {
  /** 报告期（如 2026Q3） */
  period: string;
  /** 营收（亿元） */
  revenue: number;
  /** 归母净利润（亿元） */
  netProfit: number;
  /** 总资产（亿元） */
  totalAssets: number;
  /** 毛利率（%） */
  grossMargin: number;
  revenueYoY: number;
  profitYoY: number;
}

/** 违规处理（监管处罚） */
export interface ViolationItem {
  date: string;
  /** 处罚机构（证监会 / 交易所 等） */
  agency: string;
  type: string;
  description: string;
  /** 处理措施 */
  measure: string;
}

/** 上市供应商专属财报区（非上市为 null） */
export interface SupplierFinancial {
  overview: FinancialOverview;
  violations: ViolationItem[];
  /** 利润表 */
  income: FinTable;
  /** 现金流量表 */
  cashflow: FinTable;
  /** 主要指标（季度/年度） */
  keyMetrics: FinTable;
}

/** 供应商完整档案 */
export interface SupplierProfile {
  id: number;
  name: string;
  creditCode: string;
  legalRep: string;
  status: string;
  listed: boolean;
  riskScore: number;
  judicial: JudicialRisk;
  equity: EquityStructure;
  creditReport: CreditReport;
  financial: SupplierFinancial | null;
}

/** 行情点评/趋势文本（卓创早间提示正文段落，来源 cp_market_commentary） */
export interface MarketCommentary {
  seriesCode: string;
  commentDate: string;
  region: string | null;
  summary: string | null;
  /** 影响当期市场价格变化的关键因素 */
  factors: string | null;
  /** 趋势预判 */
  trend: string | null;
  sourceName: string | null;
}

/** GET /api/v1/supply-chain/materials */
export function fetchMaterials(): Promise<{ indicators: IndicatorSeries[] }> {
  return api.get('/v1/supply-chain/materials');
}

/** GET /api/v1/supply-chain/commentary?seriesCode=...：指定序列行情点评；date 缺省取最新一条，无数据返回 null */
export function fetchCommentary(seriesCode: string, date?: string): Promise<MarketCommentary | null> {
  const dateQuery = date ? `&date=${encodeURIComponent(date)}` : '';
  return api.get(`/v1/supply-chain/commentary?seriesCode=${encodeURIComponent(seriesCode)}${dateQuery}`);
}

/** GET /api/v1/supply-chain/inventory */
export function fetchInventory(): Promise<InventoryBlock> {
  return api.get('/v1/supply-chain/inventory');
}

/** GET /api/v1/supply-chain/suppliers：供应商列表（搜索下拉数据源） */
export function fetchSuppliers(): Promise<{ suppliers: SupplierListItem[] }> {
  return api.get('/v1/supply-chain/suppliers');
}

/** GET /api/v1/supply-chain/suppliers/:id：单个供应商完整档案 */
export function fetchSupplierProfile(id: number | string): Promise<SupplierProfile> {
  return api.get(`/v1/supply-chain/suppliers/${id}`);
}
