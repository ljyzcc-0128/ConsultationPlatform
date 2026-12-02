import { http, HttpResponse, passthrough } from 'msw';

/**
 * msw mock handlers（main.tsx 在 DEV 与生产构建均挂载 worker）。
 *
 * 登录 / 会话接口的双态行为：
 * - 本地后端（vite proxy → :8080）在线：passthrough 放行到真实后端，
 *   返回真实 JWT —— 否则假 token 过不了后端 JWT 校验，所有 authenticated
 *   接口（分析中心 / 供应链等）401 → 前端清登录态 → 登录死循环。
 * - 后端离线：回退免密 mock 登录，保证纯前端开发不被阻塞。
 * 探测用的 /actuator/health 未注册 handler，按 bypass 直达网络（走 vite proxy）。
 */

const MOCK_USER = {
  userId: 'mock-user-1',
  username: 'demo',
  displayName: '演示用户',
  roles: ['ADMIN'] as const,
  provider: 'LOCAL',
  externalId: null,
};

async function backendUp(): Promise<boolean> {
  try {
    const res = await fetch('/actuator/health');
    return res.ok;
  } catch {
    return false;
  }
}

/**
 * 演示数据直出（2026-11-24）：供应链三个子页的接口固定走 mock，
 * 业务菜单直接展示演示版式（不再要求 URL 带 ?demo=1）。
 * 爬虫真实数据就绪后恢复原逻辑：`if (!demoMode() && (await backendUp())) return passthrough();`
 * 届时一并恢复本注释说明的 demoMode 函数与 main.tsx 的 DEV-only 加载。
 */

/* ---------------- 供应链看板 mock 数据（与 V1 种子指标对齐） ---------------- */

/** 近 n 天日期（YYYY-MM-DD，升序），供指标时序与物流日期使用 */
function lastDates(n: number): string[] {
  const out: string[] = [];
  const today = new Date();
  for (let i = n - 1; i >= 0; i--) {
    const d = new Date(today);
    d.setDate(today.getDate() - i);
    out.push(d.toISOString().slice(0, 10));
  }
  return out;
}

/** 近 n 个月月初（YYYY-MM-01，升序），供月度指标时序使用 */
function lastMonths(n: number): string[] {
  const out: string[] = [];
  const now = new Date();
  for (let i = n - 1; i >= 0; i--) {
    const d = new Date(now.getFullYear(), now.getMonth() - i, 1);
    out.push(`${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-01`);
  }
  return out;
}

/** 月度时序：近 values.length 个月，逐月取给定值 */
function monthlyPoints(values: number[]) {
  return lastMonths(values.length).map((date, i) => ({ date, value: values[i] }));
}

/** 围绕基准值生成带随机波动的时序（涨跌幅与 momChange 方向一致） */
function mockPoints(base: number, momChange: number, n = 30) {
  const dates = lastDates(n);
  const drift = (base * momChange) / 100 / n;
  return dates.map((date, i) => ({
    date,
    value: Number((base - drift * (n - 1 - i) + base * 0.01 * Math.sin(i * 1.7)).toFixed(4)),
  }));
}

/** 多市场 3 日对比（日期升序，值围绕基准小幅波动），用于指标展开行的多市场对比图 */
function mockSubjectTrend(markets: [string, number][]) {
  return lastDates(3).map((date, d) => ({
    date,
    points: markets.map(([subject, base], m) => ({
      subject,
      value: Number((base * (1 + 0.008 * Math.sin(d * 1.3 + m))).toFixed(2)),
    })),
  }));
}

interface MockIndicator {
  code: string;
  name: string;
  unit: string;
  source: string;
  base: number;
  /** 周环比（%），月度指标无周环比 */
  weekly: number | null;
  /** 月环比（%） */
  mom: number;
  category: string;
  frequency: string;
  /** 多市场基准值（存在时生成 3 日多市场对比 subjectTrend） */
  markets?: [string, number][];
  /** 显式时序（月度供给类指标），缺省时按 base/mom 生成 30 日时序 */
  points?: { date: string; value: number }[];
}

/** 碳酸锂周度时序（与后端 V11 种子一致：收口 7.85 万元/吨，周环比 +2.4%，月环比 -3.6%） */
const MOCK_LC_WEEKLY = [
  8.6, 8.55, 8.62, 8.55, 8.48, 8.42, 8.48, 8.55, 8.48, 8.42, 8.35, 8.28, 8.35,
  8.28, 8.22, 8.14, 8.06, 7.98, 7.85, 7.665, 7.85,
];

/** 周度日期序列（升序，末点为今天） */
function weeklyLcPoints() {
  return MOCK_LC_WEEKLY.map((value, i) => {
    const d = new Date();
    d.setDate(d.getDate() - (MOCK_LC_WEEKLY.length - 1 - i) * 7);
    return { date: d.toISOString().slice(0, 10), value };
  });
}

const MOCK_INDICATORS: MockIndicator[] = [
  { code: 'lic-lc', name: '电池级碳酸锂（99.5%）', unit: '万元/吨', source: 'SMM', base: 7.85, weekly: 2.4, mom: -3.6, category: '锂电原料', frequency: '周度 / 月度', markets: [['华东', 7.85], ['华南', 7.88], ['西南', 7.82]], points: weeklyLcPoints() },
  { code: 'spodumene', name: '锂辉石精矿（Li₂O 6%）', unit: '美元/吨', source: 'SMM', base: 1180, weekly: 1.8, mom: 4.2, category: '锂电原料', frequency: '周度 / 月度', markets: [['澳矿', 1180], ['津巴布韦 5%', 815], ['津巴布韦 5.5%', 950], ['津巴布韦 6%', 1080]] },
  { code: 'lepidolite', name: '锂云母（Li₂O 2–2.5%）', unit: '元/吨', source: 'SMM', base: 3200, weekly: 0.9, mom: 3.6, category: '锂电原料', frequency: '周度 / 月度' },
  { code: 'salt-lake-lc', name: '盐湖提锂（碳酸型）', unit: '万元/吨', source: 'SMM', base: 6.8, weekly: 1.2, mom: 2.9, category: '锂电原料', frequency: '周度 / 月度' },
  { code: 'lfp-cathode', name: '磷酸铁锂正极材料', unit: '万元/吨', source: 'SMM', base: 4.05, weekly: 1.1, mom: 2.4, category: '锂电原料', frequency: '周度 / 月度' },
  { code: 'electrolyte-lfp', name: '磷酸铁锂用电解液', unit: '万元/吨', source: 'SMM', base: 2.18, weekly: -0.8, mom: 1.6, category: '锂电原料', frequency: '周度 / 月度' },
  { code: 'cu-spot', name: '铜现货（长江有色）', unit: '万元/吨', source: 'SMM', base: 7.85, weekly: 0.6, mom: 1.4, category: '大宗金属', frequency: '周度 / 月度均价' },
  { code: 'al-spot', name: '铝现货（华东）', unit: '万元/吨', source: 'SMM', base: 2.08, weekly: -0.4, mom: 0.8, category: '大宗金属', frequency: '周度 / 月度均价' },
  { code: 'zn-spot', name: '0# 锌现货（华东）', unit: '万元/吨', source: 'SMM', base: 2.35, weekly: 0.3, mom: 1.1, category: '大宗金属', frequency: '周度 / 月度均价' },
  { code: 'spah-steel', name: 'SPA-H 容器钢', unit: '元/吨', source: 'SMM', base: 4350, weekly: 0, mom: -1.2, category: '钢材', frequency: '周度 / 月度均价' },
  { code: 'q235b-plate', name: 'Q235B 普碳板', unit: '元/吨', source: 'SMM', base: 3780, weekly: -0.3, mom: -1.8, category: '钢材', frequency: '周度 / 月度均价' },
  { code: 'gi-sheet', name: '镀锌板', unit: '元/吨', source: 'SMM', base: 4560, weekly: 0.2, mom: -0.9, category: '钢材', frequency: '周度 / 月度均价', markets: [['上海·宝钢', 4580], ['宁波·柳钢', 4520], ['乐从·鞍钢', 4450], ['重庆·晋钢', 4610]] },
  { code: 'cr-sheet', name: '冷轧板', unit: '元/吨', source: 'SMM', base: 4320, weekly: 0.1, mom: -1.5, category: '钢材', frequency: '周度 / 月度均价' },
  { code: 'hr-sheet', name: '热轧板', unit: '元/吨', source: 'SMM', base: 3650, weekly: -0.5, mom: -2.1, category: '钢材', frequency: '周度 / 月度均价' },
  { code: 'nitrogen-east', name: '氮气（华东区域）', unit: '元/吨', source: '卓创资讯', base: 500, weekly: 0, mom: 1.0, category: '工业气体', frequency: '每日早间价', markets: [['江苏', 520], ['浙江', 500], ['上海', 490], ['山东', 480], ['安徽', 510]] },
  { code: 'argon-east', name: '液氩（华东）', unit: '元/吨', source: '卓创资讯', base: 780, weekly: -1.2, mom: -2.5, category: '工业气体', frequency: '每日早间价' },
  { code: 'co2-high-purity', name: '高纯二氧化碳（华东）', unit: '元/吨', source: '卓创资讯', base: 620, weekly: 0.5, mom: 1.8, category: '工业气体', frequency: '每日早间价' },
];

/** 广期所碳酸锂仓单（每日时序，最新 6 日；前端取最新 5 日渲染日报表） */
const MOCK_WBILL_POINTS = lastDates(6).map((date, i) => ({
  date,
  value: [22760, 22910, 23220, 23160, 23340, 23760][i],
}));

/** 月度供给类指标工厂（排产 / 产量 / 开工率 / 产能 / 供需 / 进口），归入"供需与库存"分组 */
function monthlyMockInd(
  code: string,
  name: string,
  unit: string,
  source: string,
  values: number[],
  mom: number,
): MockIndicator {
  return {
    code,
    name,
    unit,
    source,
    base: values.at(-1) ?? 0,
    weekly: null,
    mom,
    category: '供需与库存',
    frequency: '月度',
    points: monthlyPoints(values),
  };
}

/** 供需与库存区块的月度供给类指标（Excel 截图标注：SMM 排产 / 产量 / 开工率 / 产能、供需平衡、海关总署锂产品进口） */
const MOCK_SUPPLY_INDICATORS: MockIndicator[] = [
  monthlyMockInd('lc-production', '碳酸锂盐厂排产', '万吨LCE', 'SMM', [6.4, 6.6, 6.7, 6.9], 3.0),
  monthlyMockInd('lc-output', '碳酸锂产量', '万吨', 'SMM', [5.9, 6.1, 6.3, 6.5], 3.2),
  monthlyMockInd('lc-operating-rate', '碳酸锂开工率', '%', 'SMM', [75.6, 77.2, 78.8, 80.2], 1.8),
  monthlyMockInd('lc-capacity', '碳酸锂产能', '万吨', 'SMM', [7.8, 7.9, 8.0, 8.1], 1.3),
  monthlyMockInd('lc-supply', '碳酸锂供给量', '万吨LCE', 'SMM', [6.9, 7.1, 7.2, 7.4], 2.8),
  monthlyMockInd('lc-demand', '碳酸锂需求量', '万吨LCE', 'SMM', [6.6, 6.9, 7.0, 7.15], 2.1),
];

/* ---------------- SC-004 供应商档案 mock（天眼查 API 数据规划） ----------------
 * 真实数据由后端按频率调用天眼查 API 后落库，前端只读库内快照：
 * - 司法风险（API 1002 · 周度）：法律诉讼 / 失信被执行人 / 被执行人
 * - 股权穿透图（API 455 · 月度）：向上穿透股东 + 向下对外投资
 * - 企业信用报告专业版（API 1035 · 月度）：工商 / 风险 / 股权综合档案
 * - 上市供应商另有：财务简析 / 违规处理 / 利润表 / 现金流量表 / 主要指标（月度）
 * mock 4 家：1 家上市 + 3 家非上市（非上市无财报区块）。
 */

const MOCK_SUPPLIER_LIST = [
  {
    id: 1,
    name: '华晟新能源科技股份有限公司',
    creditCode: '91330100MA2HY0XX1A',
    legalRep: '陈建国',
    status: '存续',
    listed: true,
    riskScore: 28,
  },
  {
    id: 2,
    name: '江州正极材料有限公司',
    creditCode: '91320594MA1WK2YY3B',
    legalRep: '刘志强',
    status: '存续',
    listed: false,
    riskScore: 42,
  },
  {
    id: 3,
    name: '宏远精密结构件制造有限公司',
    creditCode: '9144030035880ZZ66C',
    legalRep: '周海涛',
    status: '存续',
    listed: false,
    riskScore: 61,
  },
  {
    id: 4,
    name: '蓝湖电解液科技有限公司',
    creditCode: '91330206MA2899WW0D',
    legalRep: '吴文静',
    status: '在业',
    listed: false,
    riskScore: 35,
  },
];

/** 统一档案骨架：司法/股权/信用报告为必选，财报仅上市供应商提供 */
function baseProfile(id: number, judicial: unknown, equity: unknown, report: unknown) {
  const list = MOCK_SUPPLIER_LIST.find((s) => s.id === id)!;
  return { ...list, judicial, equity, creditReport: report, financial: null };
}

const MOCK_SUPPLIER_PROFILES: Record<number, unknown> = {
  1: {
    ...baseProfile(
      1,
      {
        lawsuitCount: 12,
        dishonestCount: 0,
        executedCount: 0,
        lawsuits: [
          { caseNo: '(2026)浙01民终3128号', caseRole: '被告', cause: '买卖合同纠纷', court: '杭州市中级人民法院', date: '2026-10-22', amount: '约 860 万元' },
          { caseNo: '(2026)浙0108民初4471号', caseRole: '原告', cause: '承揽合同纠纷', court: '杭州市拱墅区人民法院', date: '2026-09-18', amount: '约 120 万元' },
          { caseNo: '(2026)浙01民初1887号', caseRole: '被告', cause: '知识产权权属纠纷', court: '杭州市中级人民法院', date: '2026-07-30', amount: null },
          { caseNo: '(2025)浙0109民初6203号', caseRole: '被告', cause: '劳动争议', court: '杭州市西湖区人民法院', date: '2025-11-11', amount: '约 15 万元' },
        ],
        dishonest: [],
        executed: [],
      },
      {
        shareholders: [
          { name: '华晟控股集团有限公司', ratio: 38.6, type: '法人', depth: 1 },
          { name: '华晟投资合伙企业（有限合伙）', ratio: 12.4, type: '法人', depth: 1 },
          { name: '宁波梅山保税港区晟泽投资合伙企业（有限合伙）', ratio: 8.2, type: '法人', depth: 1 },
          { name: '陈建国', ratio: 4.9, type: '自然人', depth: 1 },
          { name: '香港中央结算有限公司', ratio: 3.1, type: '法人', depth: 1 },
          { name: '其他公众股东', ratio: 32.8, type: '法人', depth: 1 },
        ],
        investments: [
          { name: '华晟储能科技有限公司', ratio: 100, capital: '50,000 万元', status: '存续' },
          { name: '华晟材料研究院有限公司', ratio: 100, capital: '20,000 万元', status: '存续' },
          { name: '华晟海外能源（香港）有限公司', ratio: 80, capital: 'USD 8,000 万', status: '存续' },
          { name: '浙江晟芯半导体有限公司', ratio: 45, capital: '30,000 万元', status: '存续' },
          { name: '苏州晟彩包装材料有限公司', ratio: 30, capital: '5,000 万元', status: '存续' },
        ],
      },
      {
        reportDate: '2026-11-01',
        registeredCapital: '186,300 万元人民币',
        foundedDate: '2011-03-15',
        employeeCount: 5842,
        businessScope: '锂电池及材料研发、制造与销售；储能系统集成；货物及技术进出口',
        registeredAddress: '浙江省杭州市滨江区江陵路 88 号华晟大厦',
        summary: '头部储能电芯企业，AA 级综合信用。近期诉讼以日常合同纠纷为主，金额可控，无失信与被执行记录；股权结构稳定，对外投资聚焦主业扩张，整体信用风险较低。',
      },
    ),
    financial: {
      overview: { period: '2026Q3', revenue: 182.6, netProfit: 15.4, totalAssets: 421.8, grossMargin: 21.3, revenueYoY: 18.4, profitYoY: -6.2 },
      violations: [
        { date: '2026-08-12', agency: '深圳证券交易所', type: '监管函', description: '业绩预告修正滞后，净利润区间与实际值偏差超 20%', measure: '书面警示，要求限期整改' },
        { date: '2025-05-06', agency: '证监会浙江监管局', type: '行政监管措施', description: '募集资金专户使用登记不规范', measure: '责令改正并出具警示函' },
      ],
      income: {
        periods: ['2026Q3', '2026Q2', '2026Q1', '2025Q4'],
        rows: [
          { item: '营业收入（亿元）', data: [78.4, 55.2, 49.0, 68.7] },
          { item: '营业成本（亿元）', data: [61.7, 44.6, 38.9, 55.8] },
          { item: '销售费用（亿元）', data: [2.3, 1.9, 1.7, 2.6] },
          { item: '管理费用（亿元）', data: [3.1, 2.8, 2.6, 3.4] },
          { item: '研发费用（亿元）', data: [4.6, 3.8, 3.5, 4.9] },
          { item: '营业利润（亿元）', data: [5.8, 3.9, 3.6, 4.2] },
          { item: '归母净利润（亿元）', data: [5.1, 3.4, 3.2, 3.7] },
        ],
      },
      cashflow: {
        periods: ['2026Q3', '2026Q2', '2026Q1', '2025Q4'],
        rows: [
          { item: '经营活动现金流净额（亿元）', data: [9.2, 6.8, 5.4, 8.6] },
          { item: '投资活动现金流净额（亿元）', data: [-12.5, -8.3, -6.9, -15.2] },
          { item: '筹资活动现金流净额（亿元）', data: [6.0, 2.4, 3.8, -1.6] },
          { item: '期末现金及等价物余额（亿元）', data: [42.8, 40.1, 39.6, 38.2] },
        ],
      },
      keyMetrics: {
        periods: ['2026Q3', '2026Q2', '2026Q1', '2025Q4'],
        rows: [
          { item: '毛利率（%）', data: [21.3, 19.2, 20.6, 18.8] },
          { item: '净利率（%）', data: [6.5, 6.2, 6.5, 5.4] },
          { item: '资产负债率（%）', data: [54.2, 55.6, 53.8, 56.1] },
          { item: '存货周转天数（天）', data: [86, 92, 95, 101] },
          { item: '应收账款周转天数（天）', data: [68, 71, 74, 79] },
          { item: 'ROE（摊薄，%）', data: [5.8, 3.9, 3.7, 4.2] },
        ],
      },
    },
  },
  2: {
    ...baseProfile(
      2,
      {
        lawsuitCount: 7,
        dishonestCount: 0,
        executedCount: 1,
        lawsuits: [
          { caseNo: '(2026)苏0582民初5520号', caseRole: '被告', cause: '买卖合同纠纷', court: '苏州工业园区人民法院', date: '2026-11-05', amount: '约 340 万元' },
          { caseNo: '(2026)苏0582执1240号', caseRole: '被执行人', cause: '合同纠纷执行', court: '苏州工业园区人民法院', date: '2026-09-26', amount: '约 180 万元' },
          { caseNo: '(2026)苏05民终2014号', caseRole: '被告', cause: '加工合同纠纷', court: '苏州市中级人民法院', date: '2026-05-14', amount: '约 95 万元' },
        ],
        dishonest: [],
        executed: [
          { caseNo: '(2026)苏0582执1240号', court: '苏州工业园区人民法院', date: '2026-09-26', amount: '约 180 万元' },
        ],
      },
      {
        shareholders: [
          { name: '刘志强', ratio: 46.0, type: '自然人', depth: 1 },
          { name: '江州产业投资合伙企业（有限合伙）', ratio: 24.5, type: '法人', depth: 1 },
          { name: '王丽华', ratio: 15.2, type: '自然人', depth: 1 },
          { name: '苏州璞玉创业投资有限公司', ratio: 9.8, type: '法人', depth: 1 },
          { name: '其他自然人股东', ratio: 4.5, type: '自然人', depth: 1 },
        ],
        investments: [
          { name: '江州正极材料（马鞍山）有限公司', ratio: 100, capital: '18,000 万元', status: '存续' },
          { name: '江苏锂衡检测技术有限公司', ratio: 55, capital: '2,000 万元', status: '存续' },
        ],
      },
      {
        reportDate: '2026-11-01',
        registeredCapital: '12,000 万元人民币',
        foundedDate: '2016-08-22',
        employeeCount: 486,
        businessScope: '磷酸铁锂正极材料研发、生产与销售；锂电材料技术服务',
        registeredAddress: '江苏省苏州市工业园区金鸡湖大道 99 号',
        summary: '中型铁锂正极厂商。存在 1 笔被执行记录（约 180 万元）且有多起合同纠纷在诉，建议关注其回款与账期安排；股权集中于创始团队，无失信记录。',
      },
    ),
  },
  3: {
    ...baseProfile(
      3,
      {
        lawsuitCount: 18,
        dishonestCount: 1,
        executedCount: 3,
        lawsuits: [
          { caseNo: '(2026)粤0307执3891号', caseRole: '被执行人', cause: '买卖合同纠纷执行', court: '深圳市龙岗区人民法院', date: '2026-10-09', amount: '约 520 万元' },
          { caseNo: '(2026)粤03民终7742号', caseRole: '被告', cause: '承揽合同纠纷', court: '深圳市中级人民法院', date: '2026-08-21', amount: '约 260 万元' },
          { caseNo: '(2026)粤0307民初9183号', caseRole: '被告', cause: '票据追索权纠纷', court: '深圳市龙岗区人民法院', date: '2026-06-17', amount: '约 140 万元' },
          { caseNo: '(2025)粤0307执2870号', caseRole: '被执行人', cause: '劳动争议执行', court: '深圳市龙岗区人民法院', date: '2025-12-03', amount: '约 32 万元' },
        ],
        dishonest: [
          { caseNo: '(2025)粤0307执2870号', court: '深圳市龙岗区人民法院', date: '2026-02-18', performance: '未履行（有能力履行而拒不履行）' },
        ],
        executed: [
          { caseNo: '(2026)粤0307执3891号', court: '深圳市龙岗区人民法院', date: '2026-10-09', amount: '约 520 万元' },
          { caseNo: '(2026)粤0307执2105号', court: '深圳市龙岗区人民法院', date: '2026-04-15', amount: '约 96 万元' },
          { caseNo: '(2025)粤0307执2870号', court: '深圳市龙岗区人民法院', date: '2025-12-03', amount: '约 32 万元' },
        ],
      },
      {
        shareholders: [
          { name: '周海涛', ratio: 52.0, type: '自然人', depth: 1 },
          { name: '郑小娟', ratio: 28.0, type: '自然人', depth: 1 },
          { name: '深圳宏远投资发展有限公司', ratio: 20.0, type: '法人', depth: 1 },
        ],
        investments: [
          { name: '东莞宏远五金制品有限公司', ratio: 100, capital: '3,000 万元', status: '存续' },
          { name: '惠州市宏远精密压铸有限公司', ratio: 70, capital: '2,500 万元', status: '在业' },
          { name: '深圳宏远新材料科技有限公司', ratio: 40, capital: '1,000 万元', status: '注销' },
        ],
      },
      {
        reportDate: '2026-11-01',
        registeredCapital: '5,000 万元人民币',
        foundedDate: '2009-11-30',
        employeeCount: 312,
        businessScope: '精密结构件、钣金件、五金制品的研发、生产与销售',
        registeredAddress: '广东省深圳市龙岗区坂田街道宏远工业城 3 栋',
        summary: '夫妻店式家族企业，治理结构单薄。存在失信被执行记录（拒不履行）及 3 笔被执行记录，涉诉频繁且多为被告；对外投资含已注销主体，综合信用风险高，建议评估备选供应商预案。',
      },
    ),
  },
  4: {
    ...baseProfile(
      4,
      {
        lawsuitCount: 2,
        dishonestCount: 0,
        executedCount: 0,
        lawsuits: [
          { caseNo: '(2026)浙0212民初6681号', caseRole: '原告', cause: '买卖合同纠纷', court: '宁波市海曙区人民法院', date: '2026-08-08', amount: '约 60 万元' },
        ],
        dishonest: [],
        executed: [],
      },
      {
        shareholders: [
          { name: '蓝湖新材料集团股份有限公司', ratio: 55.0, type: '法人', depth: 1 },
          { name: '宁波蓝湖创业投资合伙企业（有限合伙）', ratio: 20.0, type: '法人', depth: 1 },
          { name: '吴文静', ratio: 12.5, type: '自然人', depth: 1 },
          { name: '宁波湖畔股权投资基金合伙企业（有限合伙）', ratio: 12.5, type: '法人', depth: 1 },
        ],
        investments: [
          { name: '蓝湖电解液（宜昌）有限公司', ratio: 100, capital: '25,000 万元', status: '存续' },
          { name: '浙江蓝湖氟化工科技有限公司', ratio: 65, capital: '8,000 万元', status: '存续' },
        ],
      },
      {
        reportDate: '2026-11-01',
        registeredCapital: '30,000 万元人民币',
        foundedDate: '2018-05-09',
        employeeCount: 728,
        businessScope: '锂离子电池电解液、六氟磷酸锂及功能添加剂的研发、生产与销售',
        registeredAddress: '浙江省宁波市鄞州区首南街道湖畔大厦 12 层',
        summary: '集团控股型电解液企业，依托上市公司母公司信用背书，涉诉极少且以自身维权的原告为主；产能扩张期资本开支较大，整体信用风险较低，账期条款可适度放宽。',
      },
    ),
  },
};

export const handlers: import('msw').HttpHandler[] = [
  // 最新数据日（资讯/分析中心默认筛选日期口径）；mock 环境取昨天（模拟采集资讯发布时间为前一天）
  http.get('/api/v1/contents/latest-data-date', async () => {
    if (await backendUp()) {
      return passthrough();
    }
    const d = new Date();
    d.setDate(d.getDate() - 1);
    return HttpResponse.json({ date: d.toISOString().slice(0, 10) });
  }),
  http.post('/api/auth/login', async ({ request }) => {
    if (await backendUp()) {
      return passthrough();
    }
    const body = (await request.json().catch(() => ({}))) as { username?: string };
    return HttpResponse.json({
      token: 'mock-dev-token',
      user: { ...MOCK_USER, username: body.username?.trim() || 'demo' },
    });
  }),
  http.get('/api/auth/me', async () => {
    if (await backendUp()) {
      return passthrough();
    }
    return HttpResponse.json({ ...MOCK_USER });
  }),

  /** SC-001 原材料市场指标（17 项价格 + 7 项月度供给 + 仓单，含分组 / 频率 / 环比 / 时序 / 多市场对比） */
  http.get('/api/v1/supply-chain/materials', async () => {
    const toIndicator = (ind: MockIndicator) => {
      const series = ind.points ?? mockPoints(ind.base, ind.mom);
      return {
        code: ind.code,
        name: ind.name,
        unit: ind.unit,
        dataScope: 'EXTERNAL_MARKET_DATA',
        sourceName: ind.source,
        latestValue: series.at(-1)?.value ?? ind.base,
        momChange: ind.mom,
        category: ind.category,
        frequency: ind.frequency,
        weeklyChange: ind.weekly,
        points: series,
        subjects: [],
        subjectTrend: ind.markets ? mockSubjectTrend(ind.markets) : [],
      };
    };
    return HttpResponse.json({
      indicators: [
        ...MOCK_INDICATORS.map(toIndicator),
        ...MOCK_SUPPLY_INDICATORS.map(toIndicator),
        {
          code: 'gfex-wbill-lc',
          name: '碳酸锂仓单量',
          unit: '手',
          dataScope: 'EXTERNAL_MARKET_DATA',
          sourceName: '广期所',
          latestValue: MOCK_WBILL_POINTS.at(-1)?.value ?? null,
          momChange: 9.4,
          category: '供需与库存',
          frequency: '每日',
          weeklyChange: 4.4,
          points: MOCK_WBILL_POINTS,
          subjects: [],
          subjectTrend: [],
        },
      ],
    });
  }),

  /** SC-002 供需与库存：SMM 社会库存按环节堆叠（周度，同 stack 组前端堆叠展示） */
  http.get('/api/v1/supply-chain/inventory', async () => {
    const months = ['W42', 'W43', 'W44', 'W45', 'W46'];
    return HttpResponse.json({
      months,
      series: [
        {
          name: '冶炼厂库存',
          type: 'bar',
          unit: '吨',
          dataScope: 'EXTERNAL_MARKET_DATA',
          sourceName: 'SMM',
          stack: 'inventory',
          data: [20120, 19980, 20300, 20900, 21400],
        },
        {
          name: '下游材料厂库存',
          type: 'bar',
          unit: '吨',
          dataScope: 'EXTERNAL_MARKET_DATA',
          sourceName: 'SMM',
          stack: 'inventory',
          data: [13420, 13500, 13540, 13600, 13850],
        },
        {
          name: '贸易商及其他库存',
          type: 'bar',
          unit: '吨',
          dataScope: 'EXTERNAL_MARKET_DATA',
          sourceName: 'SMM',
          stack: 'inventory',
          data: [5400, 5160, 5300, 5510, 5720],
        },
        {
          name: '碳酸锂仓单周均',
          type: 'line',
          unit: '手',
          dataScope: 'EXTERNAL_MARKET_DATA',
          sourceName: '广期所',
          data: [21500, 21850, 22400, 23100, 23600],
        },
      ],
    });
  }),

  /** SC-004 供应商搜索列表（搜索下拉数据源） */
  http.get('/api/v1/supply-chain/suppliers', async () => {
    return HttpResponse.json({ suppliers: MOCK_SUPPLIER_LIST });
  }),

  /** SC-004 单个供应商完整档案（天眼查数据落库快照） */
  http.get('/api/v1/supply-chain/suppliers/:id', async ({ params }) => {
    const id = Number(params.id);
    const profile = MOCK_SUPPLIER_PROFILES[id];
    if (profile == null) {
      return HttpResponse.json({ message: '供应商不存在' }, { status: 404 });
    }
    return HttpResponse.json(profile);
  }),
];
