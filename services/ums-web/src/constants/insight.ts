/**
 * BESS 行业情报枚举 → 中文展示映射（自定义口径，与后端白名单枚举严格一致）。
 * null 值统一展示「未确认」，避免把未知信息伪装成确定结论。
 */

export const IMPORTANCE_META: Record<string, { label: string; color: string }> = {
  P1: { label: 'P1 · 重大情报', color: '#dc2626' },
  P2: { label: 'P2 · 重要动态', color: '#d97706' },
  P3: { label: 'P3 · 一般动态', color: '#64748b' },
};

export const RELEVANCE_LABELS: Record<string, string> = {
  R3: '直接相关',
  R2: '间接相关',
  R1: '背景相关',
  R0: '无实质关联',
};

export const NOVELTY_LABELS: Record<string, string> = {
  N3: '全新事件',
  N2: '重要进展',
  N1: '补充修正',
  N0: '无实质增量',
};

export const POLICY_STATUS_LABELS: Record<string, string> = {
  Proposed: '提案阶段',
  Draft: '草案',
  Consultation: '征求意见',
  Announced: '已宣布',
  Approved: '已批准',
  Adopted: '已通过',
  Published: '已公布',
  Effective: '已生效',
  Implemented: '已实施',
  Amended: '已修订',
  Suspended: '暂停执行',
  Repealed: '已废止',
  Withdrawn: '已撤回',
  Unknown: '状态未确认',
};

export const PROJECT_STATUS_LABELS: Record<string, string> = {
  Planned: '规划中',
  Pipeline: '项目储备',
  'Tender Announced': '宣布招标',
  'Tender Open': '招标启动',
  Qualified: '通过资格预审',
  Selected: '已入选',
  Awarded: '已授标',
  Contracted: '已签约',
  FID: '已作最终投资决定',
  'Equipment Ordered': '设备已下单',
  'Under Construction': '在建',
  Operational: '已投运',
  Cancelled: '已取消',
};

export const PUBLISH_STATUS_META: Record<string, { label: string; color: string; note: string }> = {
  READY: { label: '可发布', color: '#16a34a', note: '核心事实证据充分' },
  READY_WITH_LIMITATIONS: { label: '有限发布', color: '#d97706', note: '存在待核实细节，不影响核心结论' },
  REVIEW_REQUIRED: { label: '待审核', color: '#dc2626', note: '核心状态或证据待人工确认' },
  NO_PUBLISH: { label: '仅归档', color: '#64748b', note: '不进入前端展示' },
};

export const DIRECTION_META: Record<string, { label: string; color: string }> = {
  POSITIVE: { label: '利好', color: '#16a34a' },
  NEGATIVE: { label: '利空', color: '#dc2626' },
  MIXED: { label: '双向影响', color: '#d97706' },
  NEUTRAL: { label: '无明显实质影响', color: '#64748b' },
  UNCERTAIN: { label: '尚无法判断', color: '#7c5cd6' },
};

export const CERTAINTY_LABELS: Record<string, string> = {
  CONFIRMED: '机制明确',
  CONDITIONAL: '依赖明确条件',
  POTENTIAL: '存在合理路径',
  UNCLEAR: '无法判断',
};

export const VERIFICATION_LABELS: Record<string, string> = {
  PRIMARY_VERIFIED: '已核对原始文件',
  SECONDARY_SUPPORTED: '来源正文支持',
  UNVERIFIED: '证据不足',
  CONFLICTING: '存在未解冲突',
  CALCULATED: '计算推导',
};

export const DATA_TYPE_LABELS: Record<string, string> = {
  FACT: '原文披露',
  CALCULATED: '计算数据',
  ANALYSIS: '专业分析',
  FORECAST: '未来预测',
};

/** 未知/空值统一展示 */
export const UNKNOWN_LABEL = '未确认';

/**
 * 四大分析维度 ↔ 情报分类（规范 5.1）映射。
 * 事件情报不设独立板块，按维度分布展示在 /analysis/:tab 各子页，
 * 与 v2.0 解析文档 5.2「四维度每日综述」的归类口径一致。
 */
export const DIMENSION_CATEGORIES: Record<string, readonly string[]> = {
  policy: ['政策与监管', '政策与合规', '电力市场与商业模式'],
  market: ['市场规模与趋势', '市场规模与需求'],
  industry: ['竞争格局与供应链', '技术与产品'],
  project: ['项目与招投标'],
};

export function importanceMeta(key: string | null) {
  return (key && IMPORTANCE_META[key]) || { label: '未定级', color: '#94a3b8' };
}

export function label(map: Record<string, string>, key: string | null): string {
  return (key && map[key]) || UNKNOWN_LABEL;
}
