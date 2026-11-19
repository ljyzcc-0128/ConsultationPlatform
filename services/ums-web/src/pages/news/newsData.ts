/**
 * 资讯中心 AI 分析生成内容（设计规范 v2：不直接展示全量信源原始数据，
 * 资讯由 AI 结合采集信源分析提炼生成，业务方后续基于 AI 结果调整）。
 *
 * 数据来源：数据库 cp_news 最新采集日（2026-11-10，12 条信源），
 * AI 按六大区域（本期信源均为中国区）× 四大维度归类整合，
 * 高度重合条目已合并（晋辽机制电价、东北储能市场机制、Energy Trend 企业动态）。
 */

import { REGION_LABELS, DIMENSION_LABELS } from '../../constants/analysis';

/** 区域筛选（与后端 cp_news_analysis.region 同一套常量，分析中心联动跳转依赖此一致性） */
export const AI_NEWS_REGIONS = ['全部', ...REGION_LABELS] as const;
export type Region = (typeof AI_NEWS_REGIONS)[number];

/** 维度筛选（与后端 cp_news_analysis.dimension 同一套常量） */
export const AI_NEWS_DIMENSIONS = ['全部', ...DIMENSION_LABELS] as const;
export type Dimension = (typeof AI_NEWS_DIMENSIONS)[number];

export interface AiNewsAnalysis {
  /** 核心观点（结构化要点） */
  coreViews: string[];
  /** 影响判断 */
  impact: string;
  /** 潜在机会 */
  opportunity: string;
  /** AI 重要性评分（0-100） */
  importanceScore: number;
}

export interface AiNewsItem {
  articleId: string;
  title: string;
  summary: string;
  region: Exclude<Region, '全部'>;
  dimensions: Exclude<Dimension, '全部'>[];
  sourceName: string;
  publishDate: string;
  language: 'zh-CN' | 'en';
  originalUrl: string;
  analysis: AiNewsAnalysis;
}

export const AI_NEWS_ITEMS: AiNewsItem[] = [
  {
    articleId: 'a3babe20-d4d2-4ff2-9866-414b51d9415c',
    title: '晋辽 2027 年机制电价：山西启动竞价，辽宁结果落地',
    summary:
      'AI 整合：山西启动 2027 年增量新能源项目机制电价竞价，风、光价格区间 0.20~0.32 元/度、涉及电量 69.43 亿千瓦时；辽宁同批公示 2027 年机制电价结果，光伏 0.2 元/度、风电 0.3 元/度。',
    region: '中国',
    dimensions: ['政策与合规', '市场规模与趋势'],
    sourceName: 'AI 整合（国际储能网 / 广东省水力和新能源发电工程学会）',
    publishDate: '2026-11-10',
    language: 'zh-CN',
    originalUrl: 'https://chuneng.in-en.com/html/chunengy-59927.shtml',
    analysis: {
      coreViews: [
        '山西首次组织 2027 年增量项目机制电价竞价，覆盖电量 69.43 亿千瓦时，价格区间 0.20~0.32 元/度。',
        '辽宁结果公示：光伏 0.2 元/度、风电 0.3 元/度，处于山西竞价区间下限附近。',
        '多省机制电价集中于 0.2~0.3 元/度，新能源长期收益锚点逐步清晰。',
      ],
      impact: '机制电价锁定长期收益后，新能源配储项目的收益模型可测算性显著提升，间接支撑储能投资决策。',
      opportunity: '竞价项目集中落地将带动配套储能建设与存量项目储能升级改造需求。',
      importanceScore: 76,
    },
  },
  {
    articleId: '95dfe57c-0183-4ed4-b98d-8b98b7ff1780',
    title: '东北储能市场机制：吉林调频补偿分摊 + 辽宁容量补偿 370 元/KW·年',
    summary:
      'AI 整合：吉林发布调频市场实施细则，允许配套储能参与里程补偿分摊、满足条件后可转为独立储能；辽宁建立发电侧可靠容量补偿机制，2027 年电网侧独立储能按 370 元/KW·年执行。',
    region: '中国',
    dimensions: ['政策与合规', '项目与机会'],
    sourceName: 'AI 整合（国际储能网）',
    publishDate: '2026-11-10',
    language: 'zh-CN',
    originalUrl: 'https://chuneng.in-en.com/html/chunengy-59938.shtml',
    analysis: {
      coreViews: [
        '吉林明确独立储能可参与调频里程补偿分摊，配套储能满足条件后可转为独立储能主体。',
        '辽宁对合规在运的电网侧独立储能电站给予 370 元/KW·年容量补偿（2027 年起执行）。',
        '东北率先补齐"电量 + 辅助服务 + 容量"多元收益机制，独立储能商业模式闭环。',
      ],
      impact: '独立储能收益确定性增强，项目可融资性改善，将直接激活东北地区储能项目开发。',
      opportunity: '辽宁电网侧集中式储能与吉林存量配储转独立储能存在明确的开发窗口。',
      importanceScore: 82,
    },
  },
  {
    articleId: 'bb80276c-5bd0-41bd-aaeb-2bfd1c367e4a',
    title: '广州新型储能推荐布局清单公布：电网侧集中式储能 43 个',
    summary:
      'AI 提炼：广州市发改委发布《新型储能电站推荐布局清单（2026 年）》，更新电网侧储能项目，鼓励先进新型储能技术，优先支持长时储能项目。',
    region: '中国',
    dimensions: ['政策与合规', '项目与机会'],
    sourceName: '国际储能网',
    publishDate: '2026-11-10',
    language: 'zh-CN',
    originalUrl: 'https://chuneng.in-en.com/html/chunengy-59925.shtml',
    analysis: {
      coreViews: [
        '清单更新电网侧集中式储能点位 43 个，给出明确的布局方向与规模目标。',
        '鼓励先进新型储能技术及产品，长时储能项目获优先支持。',
      ],
      impact: '为电网侧储能建设提供政策确定性，引导行业向高安全、长时技术方向发展。',
      opportunity: '入清单项目在并网与政策支持上具备确定性，可作为开发与合作的目标项目池。',
      importanceScore: 74,
    },
  },
  {
    articleId: 'f4c80379-5711-408e-ab7d-741c45d24267',
    title: '2026 年 10 月全国 19 省市储能政策汇总：34 条',
    summary:
      'AI 提炼：10 月国家及地方共发布储能相关政策 34 条，覆盖储能规划、项目管理、绿电直连、电力市场交易等多个方面。',
    region: '中国',
    dimensions: ['政策与合规'],
    sourceName: '国际储能网',
    publishDate: '2026-11-10',
    language: 'zh-CN',
    originalUrl: 'https://chuneng.in-en.com/html/chunengy-59926.shtml',
    analysis: {
      coreViews: [
        '单月政策 34 条，出台节奏持续加快。',
        '政策重心从规划引导向绿电直连、市场交易等实施细则深化。',
      ],
      impact: '政策框架持续完善，行业规范化程度与商业模式确定性同步提升。',
      opportunity: '绿电直连与交易规则细化为储能参与电力市场提供商业模式创新依据。',
      importanceScore: 68,
    },
  },
  {
    articleId: '1f411e9b-d5be-458c-a306-c64054b9812c',
    title: '国管局征集 2026-2027 年度公共机构绿色低碳转型研究成果',
    summary:
      'AI 提炼：国管局办公室发布征集通知，推动公共机构节能降碳，涉及可再生能源利用、建筑光伏一体化、光储直柔等技术方向。',
    region: '中国',
    dimensions: ['政策与合规'],
    sourceName: '广东省水力和新能源发电工程学会',
    publishDate: '2026-11-10',
    language: 'zh-CN',
    originalUrl: 'https://www.gdshe.org/article/28574.html',
    analysis: {
      coreViews: [
        '征集聚焦公共机构节能降碳技术应用与示范。',
        '光储直柔等"储能 + 建筑"方向被列为重点领域。',
      ],
      impact: '公共机构场景为光储应用提供规模化、标准化的示范市场。',
      opportunity: '公共机构光储直柔项目可作为标准化产品与解决方案的切入场景。',
      importanceScore: 52,
    },
  },
  {
    articleId: 'e9cdaf87-9d6d-44c8-a0ce-3caa7fce8779',
    title: '广东"十五五"自然资源规划：探索林业碳票与海洋碳汇核算',
    summary:
      'AI 提炼：广东省政府办公厅发布《自然资源保护利用"十五五"规划》，提出 2030 年国土空间规划一体化目标，探索林业碳票制度与海洋碳汇核算。',
    region: '中国',
    dimensions: ['政策与合规'],
    sourceName: '广东省水力和新能源发电工程学会',
    publishDate: '2026-11-10',
    language: 'zh-CN',
    originalUrl: 'https://www.gdshe.org/article/28576.html',
    analysis: {
      coreViews: [
        '规划提出 2030 年国土空间开发保护格局一体化目标。',
        '探索林业碳票制度与海洋碳汇核算，推进生态产品价值实现。',
      ],
      impact: '生态产品价值机制完善，为绿色项目提供碳汇收益补充通道。',
      opportunity: '储能与生态修复、绿色矿山建设结合的项目存在政策空间。',
      importanceScore: 40,
    },
  },
  {
    articleId: '8b05b5d3-838b-4260-a356-dc4ade049d5c',
    title: '全球储能企业动态：订单、合作与产能齐发力',
    summary:
      'AI 整合（Energy Trend 四条快讯）：TCL Solar 与宏源绿能披露超 620MW 组件订单更新；Sungrow、禾迈、鹏城无线等发布多项储能合作与订单；杉杉股份、同禾科技等推进四大储能项目；CALB 联合国企合资成立新公司。',
    region: '中国',
    dimensions: ['行业与竞品', '项目与机会'],
    sourceName: 'AI 整合（Energy Trend 4 条）',
    publishDate: '2026-11-10',
    language: 'zh-CN',
    originalUrl: 'https://www.energytrend.com/news/20261110-52485.html',
    analysis: {
      coreViews: [
        'TCL Solar 与宏源绿能组件订单更新超 620MW（600MW 地面项目交付 + 5.62MW 屋顶分布式并网）。',
        'Sungrow、禾迈、鹏城无线等接连披露储能合作与订单，市场扩张提速。',
        '杉杉股份、同禾科技等企业推进四大储能项目，产能与项目并行落地。',
        'CALB 与国企合资成立邯郸方航新能源，绑定产能基地与市场资源。',
      ],
      impact: '龙头企业加速绑定订单与产能，行业集中度与交付确定性同步提升，竞争门槛抬升。',
      opportunity: '产能与订单扩张期为系统集成商与核心配套供应商带来合作窗口。',
      importanceScore: 72,
    },
  },
];

/** 资讯列表缩略占位图（在线生成，统一储能场景图） */
export const NEWS_THUMB_URL =
  'https://trae-api-cn.mchost.guru/api/ide/v1/text_to_image?prompt=' +
  encodeURIComponent(
    'grid scale battery energy storage container units with solar panels, clean modern industrial photo, blue tones',
  ) +
  '&image_size=square';
