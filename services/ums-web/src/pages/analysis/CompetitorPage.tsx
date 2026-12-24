import { useEffect, useMemo, useState } from 'react';
import { Select, Spin, Table } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import {
  BarChartOutlined,
  DashboardOutlined,
  ExperimentOutlined,
  RobotOutlined,
  RocketOutlined,
  StarFilled,
  TeamOutlined,
} from '@ant-design/icons';
import dayjs from 'dayjs';
import { LazyChart } from '../../components/LazyChart';
import { useAuth } from '../../auth/AuthContext';
import { getErrorMessage } from '../../api/client';
import {
  fetchCompetitorOverview,
  type AnalysisInsight,
  type CompetitorOverview,
  type ProductItem,
  type ShareItem,
  type ShipmentItem,
} from '../../api/competitor';
import { CompetitorDetailDrawer } from './CompetitorDetailDrawer';
import { CompetitorManageDrawer } from './CompetitorManageDrawer';

/**
 * 竞品页（分析中心·行业与竞品维度，挂载在 /analysis/industry 顶部）。
 * 布局对齐客户要求（左图右文）：
 * 1. 顶部筛选工具条：细分市场 Tab + 区域 + 容量段 + 数据口径标注
 * 2. 核心竞对情报卡 ×N（唯一动态落点：Logo + 重点对标 + 统计 + 最新动态要点）
 * 3. 主体上下分栏：上=竞争格局概览（签约/订单容量份额环形图+图例 | 签约/订单容量柱图）；
 *    下=产品与技术对标分析（按容量段分组 + 技术路线/卖点/解决痛点）
 * 数据源 GET /api/v1/analysis/competitor/overview（服务端一次聚合，支持 region 入参），
 * 全部为每日信源爬取的真实数据（cp_competitor_event，is_demo=0）。
 */

/** 环形图配色（绿系 + 灰=其他） */
const PIE_COLORS = ['#166534', '#16a34a', '#0d9488', '#84cc16', '#eab308', '#d7e3da'];
/** 品牌 Logo 底色（设计稿品牌色近似） */
const BRAND_COLORS = ['#111827', '#dc2626', '#e11d48', '#2563eb', '#0d9488'];
/** 竞争格局细分 Tab（联动竞对卡/竞争格局图表/产品对标；份额与出货按细分口径展示） */
const MARKET_TABS = ['大储', '工商储', '户储'];
/** 区域筛选项（欧洲/澳洲等；后端按区域返回，无区域数据回退全球口径） */
const REGIONS = ['全球', '中国', '欧洲', '澳洲', '北美', '亚太', '中东', '拉美'];
/**
 * 时间窗口四档：value 为后端 range 参数（1d/7d/30d/90d），label 为按钮文案，
 * text 用于口径标注。仅约束事件类模块（份额容量聚合/竞对卡跟踪数/最新动态），
 * 产品与技术对标为静态规格，不随窗口变化。
 */
const RANGES = [
  { value: '1d', label: '1天', text: '近 1 天' },
  { value: '7d', label: '7天', text: '近 7 天' },
  { value: '30d', label: '1月', text: '近 30 天' },
  { value: '90d', label: '3月', text: '近 90 天' },
];
/** 容量段"全部"选项 */
const CAPACITY_ALL = '全部';
/** 竞对卡动态列表默认展示条数（完整列表在详情页展示） */
const DEFAULT_LIST_LIMIT = 3;
/** 长尾汇总行名（份额/出货统计中固定排末位、渲染灰色） */
const OTHER_LABEL = '其他';
/** AI 竞争格局研判缺失时的静态说明（回退文案，不展示 AI 卡） */
const LANDSCAPE_FALLBACK =
  '当前窗口内竞争格局数据积累中，暂无法生成 AI 研判。可在更长时间范围或切换细分市场后，查看头部企业签约/订单容量分布与技术对标。';

/** 产品缩略图（储能集装箱实拍风格占位图） */
const THUMB_IMG =
  'https://trae-api-cn.mchost.guru/api/ide/v1/text_to_image?prompt=' +
  encodeURIComponent(
    'white battery energy storage container cabinet, industrial BESS product photo, clean light background, photorealistic',
  ) +
  '&image_size=square';

/** 容量段标签（容量值+单位，如 6.25MWh；作为分组键与筛选项） */
const capLabel = (p: ProductItem) =>
  p.capacityValue != null ? `${p.capacityValue}${p.capacityUnit ?? ''}` : '未标注容量';
/** 容量数值归一到 kWh（跨单位排序用：MWh×1000） */
const capKwh = (p: ProductItem) => {
  if (p.capacityValue == null) return -1;
  return (p.capacityUnit ?? '').toUpperCase().startsWith('MWH') ? p.capacityValue * 1000 : p.capacityValue;
};

/** 价值定位/核心卖点主题（关键词聚类，用于卖点挖掘与新品迭代方向） */
const SELLING_THEMES: { key: string; kw: string[] }[] = [
  { key: '安全防护', kw: ['安全', '消防', '阻燃', '防爆', '预警', '防护'] },
  { key: '长循环寿命', kw: ['循环', '寿命', '零衰减', '衰减'] },
  { key: '高效低损', kw: ['效率', '损耗', '高效', '充放'] },
  { key: '一体化交付', kw: ['一体化', '交钥匙', '全站', '预装'] },
  { key: '降本增效', kw: ['成本', '降本', '度电', '经济'] },
  { key: '智能运维', kw: ['运维', '智能', '云端', '监测', '数字'] },
  { key: '环境适应', kw: ['低温', '高温', '宽温', '高海拔', '防沙'] },
];

/** 文本命中的主题标签（默认按卖点主题聚类） */
const matchThemes = (text: string, themes = SELLING_THEMES): string[] =>
  themes.filter((t) => t.kw.some((k) => text.includes(k))).map((t) => t.key);


export function CompetitorPage() {
  const [data, setData] = useState<CompetitorOverview | null>(null);
  const [error, setError] = useState<string | null>(null);
  /** 区域筛选：驱动份额/出货（后端按区域返回，无区域数据回退全球）与竞对卡动态要点 */
  const [region, setRegion] = useState('全球');
  /** 时间窗口：驱动事件类模块（份额容量聚合/竞对卡跟踪数/最新动态），缺省近 30 天 */
  const [range, setRange] = useState('30d');
  /** 容量段筛选：仅驱动右侧产品与技术对标表分组（分层下沉） */
  const [capacitySegment, setCapacitySegment] = useState(CAPACITY_ALL);
  const [marketTab, setMarketTab] = useState('大储');
  /** 查看详情抽屉：competitorId 非空即打开（color 与竞品卡 Logo 底色一致） */
  const [detailId, setDetailId] = useState<number | null>(null);
  const [detailColor, setDetailColor] = useState(BRAND_COLORS[0]);
  /** 管理关注企业抽屉（仅 ADMIN） */
  const [manageOpen, setManageOpen] = useState(false);
  /** 主档变更后刷新竞品卡（管理抽屉保存/导入后 +1 触发重新拉取） */
  const [refreshTick, setRefreshTick] = useState(0);
  /** 管理入口仅管理员可见（角色在 user.roles 上） */
  const { user } = useAuth();
  const isAdmin = (user?.roles ?? []).includes('ADMIN');

  useEffect(() => {
    let cancelled = false;
    // 区域/时间窗口变化或主档变更后重新拉取（保留旧数据渲染，避免整页 loading 闪烁）
    fetchCompetitorOverview(region, range)
      .then((d) => { if (!cancelled) { setData(d); setError(null); } })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); });
    return () => { cancelled = true; };
  }, [region, range, refreshTick]);

  /** 当前窗口口径文案（用于口径标注与空态提示） */
  const rangeText = RANGES.find((r) => r.value === range)?.text ?? '近 30 天';

  /**
   * 核心竞对卡：细分 Tab 联动（仅显示覆盖该细分的企业）。
   * 关注名单扩充后（各区域竞品动态跟踪名单），展示上限放宽至 8 张：
   * 有动态的企业按跟踪条数排前，名单新增企业（暂无动态）排后补位展示空卡。
   */
  const topCompetitors = useMemo(() => {
    const list = data?.competitors ?? [];
    const scoped = list.filter((c) => c.segments.includes(marketTab));
    return [...scoped].sort((a, b) => b.trackCount - a.trackCount).slice(0, 8);
  }, [data, marketTab]);

  /** 竞对卡最新动态要点来源：区域筛选（仅约束 AI 抽取事件） */
  const events = useMemo(
    () => (data?.events ?? []).filter(
      (e) => !(region !== '全球' && e.newsId && (e.region ?? '') !== region),
    ),
    [data, region],
  );

  /** 细分 Tab 范围内的产品行（仅该细分） */
  const scopedProducts = useMemo(() => {
    const list = data?.products ?? [];
    return list.filter((p) => p.segment === marketTab);
  }, [data, marketTab]);

  /** 容量段选项：随细分范围内产品动态生成（容量值降序） */
  const capacityOptions = useMemo(() => {
    const byLabel = new Map<string, number>();
    for (const p of scopedProducts) {
      byLabel.set(capLabel(p), capKwh(p));
    }
    const labels = [...byLabel.entries()].sort((a, b) => b[1] - a[1]).map(([l]) => l);
    return [CAPACITY_ALL, ...labels];
  }, [scopedProducts]);

  /** 产品对标分组：按容量段分组（容量值降序），组内按企业产出头部品牌对标 */
  const capacityGroups = useMemo(() => {
    const rows = capacitySegment === CAPACITY_ALL
      ? scopedProducts
      : scopedProducts.filter((p) => capLabel(p) === capacitySegment);
    const map = new Map<string, ProductItem[]>();
    for (const p of rows) {
      const key = capLabel(p);
      const arr = map.get(key);
      if (arr) arr.push(p); else map.set(key, [p]);
    }
    return [...map.entries()]
      .sort((a, b) => capKwh(b[1][0]) - capKwh(a[1][0]))
      .map(([label, groupRows]) => ({ label, rows: groupRows }));
  }, [scopedProducts, capacitySegment]);

  /** 新品/迭代动态：事件类型为「新品发布」或 AI 分类为「新品」，按日期倒序 */
  const newProducts = useMemo(() =>
    events
      .filter((e) => e.eventType === '新品发布' || e.eventCategory === '新品')
      .slice()
      .sort((a, b) => (b.eventDate ?? '').localeCompare(a.eventDate ?? '')),
    [events]);

  /** 新品迭代方向：新品事件标题/摘要命中的主题标签（频次降序） */
  const newProductDirections = useMemo(() => {
    const map = new Map<string, number>();
    for (const e of newProducts) {
      for (const t of matchThemes(`${e.title}${e.summary ?? ''}`)) map.set(t, (map.get(t) ?? 0) + 1);
    }
    return [...map.entries()].sort((a, b) => b[1] - a[1]).map(([t]) => t);
  }, [newProducts]);

  /** 细分 Tab 切换：重置容量段（容量段选项随细分变化） */
  const changeMarketTab = (t: string) => {
    setMarketTab(t);
    setCapacitySegment(CAPACITY_ALL);
  };

  /** 竞争格局概览当前细分的数据（markets 匹配项，无数据返回 null 显示"整理中"） */
  const currentMarket = useMemo(
    () => data?.markets.find((m) => m.segment === marketTab) ?? null,
    [data, marketTab],
  );

  if (error) {
    // 竞品数据加载失败不阻塞页面，仅提示
    return (
      <div className="cp-section">
        <h3 className="cp-section-head">竞争格局概览</h3>
        <p className="cp-empty-note">竞品数据加载失败：{error}</p>
      </div>
    );
  }
  if (!data) {
    return (
      <div className="cp-loading">
        <Spin />
      </div>
    );
  }

  /** AI 竞争格局研判（未生成时为 null，回退静态说明） */
  const landscape: AnalysisInsight | null = data.landscape;

  const brandColor = (name: string) => {
    // 按全量竞对名单取索引（与卡片/表格 logo 颜色一致；查无时兜底首色）
    const idx = data.competitors.findIndex((c) => c.name === name);
    return BRAND_COLORS[idx >= 0 ? idx % BRAND_COLORS.length : 0];
  };

  const productColumns: ColumnsType<ProductItem> = [
    {
      title: '企业',
      dataIndex: 'companyName',
      width: 116,
      render: (name: string) => (
        <span className="cp-cell-brand">
          <span className="cp-logo sm" style={{ background: brandColor(name) }}>{name.slice(0, 1)}</span>
          {name}
        </span>
      ),
    },
    {
      title: '代表产品',
      dataIndex: 'productName',
      width: 150,
      render: (name: string) => (
        <span className="cp-prod-cell"><img className="cp-prod-img" src={THUMB_IMG} alt="" />{name}</span>
      ),
    },
    {
      title: '产品类型',
      dataIndex: 'productType',
      width: 88,
      render: (v: string | null) => (v ? <span className="cp-seg-tag">{v}</span> : '-'),
    },
    {
      title: '容量',
      key: 'capacity',
      width: 96,
      render: (_: unknown, r: ProductItem) =>
        r.capacityValue != null
          ? `${r.capacityValue}${r.capacityUnit ?? ''}`
          : <span className="cp-dash">—</span>,
    },
    {
      title: '系统效率',
      dataIndex: 'efficiencyPct',
      width: 80,
      render: (v: number | null) => (v != null ? `${v}%` : '-'),
    },
    {
      title: '价格(元/Wh)',
      dataIndex: 'pricePerWh',
      width: 100,
      render: (v: number | null) =>
        v != null ? <span className="cp-price-val" title="资讯抽取报价">{v.toFixed(3)}</span> : <span className="cp-dash">—</span>,
    },
    {
      title: '技术路线',
      dataIndex: 'techRoute',
      width: 148,
      render: (v: string | null) => (v
        ? v.split(/[、,\s]+/).filter(Boolean).map((t) => <span key={t} className="cp-tech-tag">{t}</span>)
        : '-'),
    },
    { title: '整体方案', dataIndex: 'overallSolution', ellipsis: true, render: (v) => v ?? '-' },
    { title: '安全方案', dataIndex: 'safetyPlan', ellipsis: true, render: (v) => v ?? '-' },
    { title: '核心卖点', dataIndex: 'sellingPoint', ellipsis: true, render: (v) => v ?? '-' },
    { title: '价值定位', dataIndex: 'valuePositioning', ellipsis: true, render: (v) => v ?? '-' },
    { title: '解决痛点', dataIndex: 'painPoint', ellipsis: true, render: (v) => v ?? '-' },
  ];

  return (
    <div className="cp-page" data-testid="competitor-page">
      {/* 页头：面包屑 + 标题/副标题 + 行内筛选（对齐设计稿） */}
      <div className="cp-head">
        <div className="cp-head-info">
          <p className="cp-crumb">分析中心 / 行业与竞品</p>
          <div className="cp-title-row">
            <span className="cp-title-icon"><DashboardOutlined /></span>
            <h2>行业与竞品</h2>
            <p className="cp-sub">全球储能竞争格局、重点企业动态与产品技术对标</p>
          </div>
        </div>
        <div className="cp-head-filters">
          <span className="cp-filter">
            <label>时间</label>
            <div className="cp-range-btns inline" data-testid="competitor-range">
              {RANGES.map((r) => (
                <button
                  key={r.value}
                  type="button"
                  className={r.value === range ? 'is-active' : ''}
                  onClick={() => setRange(r.value)}
                >
                  {r.label}
                </button>
              ))}
            </div>
          </span>
          <span className="cp-filter">
            <label>区域</label>
            <Select
              size="small"
              value={region}
              onChange={setRegion}
              options={REGIONS.map((v) => ({ value: v, label: v }))}
            />
          </span>
          <span className="cp-filter">
            <label>容量段</label>
            <Select
              size="small"
              value={capacitySegment}
              onChange={setCapacitySegment}
              options={capacityOptions.map((v) => ({ value: v, label: v }))}
            />
          </span>
        </div>
      </div>

      {/* 数据口径标注（统计类季度更新；动态类周更；均按所选时间窗口） */}
      <div className="cp-meta-bar">
        <span>统计口径：{rangeText}信源事件聚合 · 按企业×细分×区域</span>
        <span className="cp-meta-sep" />
        <span>动态口径：{rangeText} · 周更</span>
      </div>

      {/* 核心竞对情报（浅绿面板 + 白色卡片；页面唯一动态落点） */}
      <section className="cp-section cp-section-green">
        <div className="cp-section-head">
          <span className="cp-section-icon white"><TeamOutlined /></span>
          <h3>核心竞对情报</h3>
          <p className="cp-sub">我们重点关注的对标企业最新动态与竞争动向</p>
          <span className="cp-flex" />
          {isAdmin && (
            <button type="button" className="cp-link" onClick={() => setManageOpen(true)}>
              管理关注企业
            </button>
          )}
        </div>
        <div className="cp-cards" data-testid="competitor-cards">
          {topCompetitors.length === 0 && (
            <p className="cp-empty-note">「{marketTab}」细分暂无覆盖企业，请切换其他细分查看。</p>
          )}
          {topCompetitors.map((c) => {
            // 最新动态要点：该企业动态按日期倒序（供卡片列表与分类标签使用）
            const latest = events
              .filter((e) => e.companyName === c.name)
              .slice()
              .sort((a, b) => (b.eventDate ?? '').localeCompare(a.eventDate ?? ''));
            // 分类标签取自当前企业动态覆盖的 AI 事件类型（去重、按最新动态先后排列）
            const typeTags = [...new Set(latest.map((e) => e.eventType).filter(Boolean))];
            return (
              <CompetitorCard
                key={c.id}
                name={c.name}
                logoUrl={c.logoUrl}
                color={brandColor(c.name)}
                trackCount={c.trackCount}
                importantCount={c.keyEventCount}
                tags={typeTags}
                items={latest.map((e) => e.title)}
                emptyText={`${rangeText}暂无跟踪动态`}
                onDetail={() => {
                  setDetailId(c.id);
                  setDetailColor(brandColor(c.name));
                }}
              />
            );
          })}
        </div>
      </section>

      {/* 主体上下分栏：上=竞争格局概览（图），下=产品与技术对标（文） */}
      <div className="cp-main-grid">
        <section className="cp-section" data-testid="competitor-landscape">
          <div className="cp-section-head">
            <span className="cp-section-icon"><BarChartOutlined /></span>
            <h3>竞争格局概览</h3>
            <span className="cp-flex" />
            <div className="cp-pill-tabs">
              {MARKET_TABS.map((t) => (
                <button
                  key={t}
                  type="button"
                  className={t === marketTab ? 'is-active' : ''}
                  onClick={() => changeMarketTab(t)}
                >
                  {t}
                </button>
              ))}
            </div>
          </div>
          {currentMarket ? (
            <MarketCharts year={data.statYear} market={currentMarket} />
          ) : (
            <p className="cp-empty-note">
              「{marketTab}」在{rangeText}窗口内暂无签约/订单容量数据，可切换更长时间范围。
            </p>
          )}
        </section>

        {/* AI 竞争格局研判（landscape 非空时展示；为空回退静态格局说明） */}
        <section className="cp-section" data-testid="competitor-ai-landscape">
          <div className="cp-section-head">
            <span className="cp-section-icon"><RobotOutlined /></span>
            <h3>AI 竞争格局研判</h3>
            {landscape && <p className="cp-sub">AI 生成 · 竞争格局方向性结论</p>}
            <span className="cp-flex" />
            {landscape && (landscape.aiModel || landscape.generatedAt) && (
              <span className="cp-ai-source">
                {landscape.aiModel}
                {landscape.generatedAt ? ` · ${dayjs(landscape.generatedAt).format('YYYY-MM-DD HH:mm')}` : ''}
              </span>
            )}
          </div>
          {landscape ? (
            <div className="cp-ai">
              <h4 className="cp-ai-headline">{landscape.headline}</h4>
              <p className="cp-ai-judgment">{landscape.judgment}</p>
              <p className="cp-ai-body">{landscape.analysis}</p>
              <div className="cp-ai-cols">
                <AiCol title="驱动因素" items={landscape.drivers} />
                <AiCol title="风险提示" tone="risk" items={landscape.risks} />
                <AiCol title="建议动作" tone="action" items={landscape.actions} />
              </div>
              {landscape.annotations.length > 0 && (
                <div className="cp-ai-foot">
                  {landscape.annotations.map((a, i) => (
                    <span className="cp-ai-ann" key={i}>{a.text}</span>
                  ))}
                </div>
              )}
            </div>
          ) : (
            <p className="cp-empty-note">{LANDSCAPE_FALLBACK}</p>
          )}
        </section>

        <section className="cp-section" data-testid="competitor-products">
          <div className="cp-section-head">
            <span className="cp-section-icon"><ExperimentOutlined /></span>
            <h3>产品与技术对标分析</h3>
            <span className="cp-flex" />
            <span className="cp-table-note">按容量段分组 · 头部品牌技术路线</span>
          </div>
          {capacityGroups.length === 0 && (
            <p className="cp-empty-note">该筛选条件下暂无产品对标数据，请调整细分市场或容量段。</p>
          )}
          {capacityGroups.map((g) => (
            <div className="cp-cap-group" key={g.label}>
              <div className="cp-cap-group-head">
                <span className="cp-cap-badge">{g.label}</span>
                <span className="cp-cap-sub">头部品牌技术路线对标 · {g.rows.length} 款</span>
              </div>
              <Table
                size="small"
                rowKey={(r) => `${r.companyName}-${r.productName}`}
                dataSource={g.rows}
                pagination={false}
                scroll={{ x: 1360 }}
                columns={productColumns}
              />
            </div>
          ))}
        </section>

        {/* 新品发布与技术迭代（重点跟踪新品发布的节奏与方向） */}
        <section className="cp-section" data-testid="competitor-newproducts">
          <div className="cp-section-head">
            <span className="cp-section-icon"><RocketOutlined /></span>
            <h3>新品发布与技术迭代</h3>
            <p className="cp-sub">{rangeText} · 头部品牌新品/技术动向</p>
            <span className="cp-flex" />
            <span className="cp-table-note">{newProducts.length} 条新品动态</span>
          </div>
          {newProducts.length === 0 ? (
            <p className="cp-empty-note">{rangeText}暂无新品发布/迭代动态，可切换更长时间范围。</p>
          ) : (
            <>
              <ul className="cp-timeline">
                {newProducts.slice(0, 8).map((e) => (
                  <li key={e.id}>
                    <span className="cp-tl-date">{e.eventDate ? dayjs(e.eventDate).format('MM-DD') : '—'}</span>
                    <span className="cp-tl-dot" />
                    <div className="cp-tl-body">
                      <p className="cp-tl-title">
                        <span className="cp-logo sm" style={{ background: brandColor(e.companyName) }}>{e.companyName.slice(0, 1)}</span>
                        {e.title}
                      </p>
                      {e.summary && <p className="cp-tl-sum">{e.summary}</p>}
                    </div>
                  </li>
                ))}
              </ul>
              {newProductDirections.length > 0 && (
                <div className="cp-chip-row cp-tl-dirs">
                  <span className="cp-panel-sub">迭代方向</span>
                  {newProductDirections.map((d) => <span key={d} className="cp-sell-chip">{d}</span>)}
                </div>
              )}
            </>
          )}
        </section>
      </div>

      {/* 查看详情抽屉（企业档案/位次/AI 研判/容量/时间线/产品） */}
      <CompetitorDetailDrawer
        competitorId={detailId}
        color={detailColor}
        onClose={() => setDetailId(null)}
      />
      {/* 管理关注企业抽屉（仅 ADMIN；保存/导入后刷新竞品卡） */}
      <CompetitorManageDrawer
        open={manageOpen}
        onClose={() => setManageOpen(false)}
        onSaved={() => setRefreshTick((t) => t + 1)}
      />
    </div>
  );
}

/**
 * 核心竞对情报卡（组件化）：从上到下固定结构——
 * 1. 头部行：Logo + 企业名 + 【重点对标】（可点击隐藏的开关）
 * 2. KPI 行：本期跟踪 / 重要动态（大号加粗深绿数字）
 * 3. 分类标签行：动态胶囊标签，自动换行
 * 4. 动态列表区：默认最多展示 3 条（完整列表在「查看详情」抽屉展示）；无数据进入空状态
 * 5. 卡片右下角：文字按钮「查看详情」（打开详情抽屉；无动态时仍可查看企业档案）
 */
function CompetitorCard({
  name,
  logoUrl,
  color,
  trackCount,
  importantCount,
  tags,
  items,
  emptyText,
  onDetail,
}: {
  name: string;
  logoUrl: string | null;
  color: string;
  trackCount: number;
  importantCount: number;
  tags: string[];
  items: string[];
  emptyText: string;
  /** 打开企业详情抽屉 */
  onDetail: () => void;
}) {
  /** 重点对标标签开关（显示 / 隐藏） */
  const [focusOn, setFocusOn] = useState(true);
  const empty = items.length === 0;
  /** 列表默认最多展示 DEFAULT_LIST_LIMIT 条，完整列表后续在「查看详情」页展示 */
  const shown = items.slice(0, DEFAULT_LIST_LIMIT);

  return (
    <div className={`cp-card${empty ? ' is-empty' : ''}`}>
      {/* 1. 头部行 */}
      <div className="cp-card-top">
        <span className="cp-logo" style={{ background: color }}>
          {logoUrl ? <img src={logoUrl} alt={name} /> : name.slice(0, 1)}
        </span>
        <span className="cp-card-name">{name}</span>
        {focusOn && (
          <button
            type="button"
            className="cp-key-tag"
            title="点击隐藏该标签"
            onClick={() => setFocusOn(false)}
          >
            <StarFilled /> 重点对标
          </button>
        )}
      </div>

      {/* 2. KPI 数据行 */}
      <div className="cp-card-stats">
        <span className="cp-stat"><b>{trackCount}<i>条</i></b><small>本期跟踪</small></span>
        <span className="cp-stat"><b>{importantCount}<i>项</i></b><small>重要动态</small></span>
      </div>

      {/* 3. 分类标签行 */}
      {tags.length > 0 && (
        <div className="cp-card-tags">
          {tags.map((t) => <span key={t} className="cp-type-tag">{t}</span>)}
        </div>
      )}

      {/* 4. 动态列表区 / 空状态 */}
      {empty ? (
        <div className="cp-card-empty">
          <svg width="30" height="30" viewBox="0 0 34 34" fill="none" aria-hidden="true">
            <rect x="4" y="7" width="26" height="20" rx="3" stroke="#b8c6bd" strokeWidth="1.6" />
            <path d="M4 13h26" stroke="#b8c6bd" strokeWidth="1.6" />
            <path d="M10 20h6" stroke="#b8c6bd" strokeWidth="1.6" strokeLinecap="round" />
            <path d="M10 24h11" stroke="#cfd9d2" strokeWidth="1.6" strokeLinecap="round" />
          </svg>
          <p>{emptyText}</p>
        </div>
      ) : (
        <ul className="cp-card-bullets">
          {shown.map((t) => <li key={t}>{t}</li>)}
        </ul>
      )}

      {/* 5. 卡片右下角：查看详情（无动态时仍可查看企业档案） */}
      <div className="cp-card-foot">
        <button type="button" className="cp-card-detail" onClick={onDetail}>
          查看详情 →
        </button>
      </div>
    </div>
  );
}

/** AI 研判要点分组（驱动因素/风险提示/建议动作；空数组兜底） */
function AiCol({ title, items, tone }: { title: string; items: string[]; tone?: 'risk' | 'action' }) {
  return (
    <div className="cp-ai-col">
      <p className={`cp-ai-col-title${tone ? ` is-${tone}` : ''}`}>{title}</p>
      {items.length > 0 ? (
        <ul className="cp-ai-list">
          {items.map((t, i) => <li key={i}>{t}</li>)}
        </ul>
      ) : (
        <p className="cp-empty-note">暂无</p>
      )}
    </div>
  );
}

/** 容量自适应单位：GWh / MWh / kWh（工商储、户储量级小，写死 GWh 会显示为 0.0） */
function fmtCapacity(gwh: number): { value: string; unit: string } {
  if (gwh >= 1) {
    return { value: Number(gwh).toFixed(2), unit: 'GWh' };
  }
  const mwh = gwh * 1000;
  if (mwh >= 1) {
    return { value: mwh >= 10 ? mwh.toFixed(0) : mwh.toFixed(1), unit: 'MWh' };
  }
  return { value: (gwh * 1_000_000).toFixed(0), unit: 'kWh' };
}

/** 竞争格局图表网格（左图：环形图+图例 | 签约/订单容量柱图；不含洞察面板） */
function MarketCharts({
  year,
  market,
}: {
  year: number;
  market: {
    segment: string;
    totalInstallGwh: number;
    shares: ShareItem[];
    shipments: ShipmentItem[];
  };
}) {
  // 「其他」长尾行固定排末位：饼图配色按序分配（末位=灰），柱图 x 轴同样置末
  const orderedShares = [...market.shares.filter((s) => s.companyName !== OTHER_LABEL),
    ...market.shares.filter((s) => s.companyName === OTHER_LABEL)];
  const orderedShipments = [...market.shipments.filter((s) => s.companyName !== OTHER_LABEL),
    ...market.shipments.filter((s) => s.companyName === OTHER_LABEL)];
  const total = fmtCapacity(market.totalInstallGwh);
  const maxShip = Math.max(0, ...orderedShipments.map((s) => s.shipmentGwh || 0));
  // 柱图单位随最大值自适应：GWh / MWh / kWh（避免工商储、户储柱值全为 0）
  const barUnit = maxShip >= 1 ? 'GWh' : maxShip >= 0.001 ? 'MWh' : 'kWh';
  const barFactor = barUnit === 'GWh' ? 1 : barUnit === 'MWh' ? 1000 : 1_000_000;
  const barData = orderedShipments.map((s) => +(s.shipmentGwh * barFactor).toFixed(2));
  return (
    <div className="cp-market-grid">
      <div className="cp-panel">
        <p className="cp-panel-title">{market.segment}签约/订单容量份额（{year}）</p>
        <div className="cp-share-wrap">
          <div className="cp-donut">
            <LazyChart
              height={240}
              option={{
                color: PIE_COLORS,
                tooltip: { trigger: 'item', formatter: '{b}: {c}%（占比 {d}%）' },
                series: [{
                  type: 'pie',
                  radius: ['56%', '82%'],
                  center: ['50%', '50%'],
                  label: { show: false },
                  data: orderedShares.map((s) => ({ name: s.companyName, value: s.marketSharePct })),
                }],
                graphic: [{
                  type: 'text',
                  left: 'center',
                  top: 'middle',
                  style: {
                    text: `${total.value}\n${total.unit}\n（${market.segment}订单容量）`,
                    textAlign: 'center',
                    fill: '#14532d',
                    fontSize: 15,
                    fontWeight: 'bold',
                    lineHeight: 19,
                  },
                }],
              }}
            />
          </div>
          <ul className="cp-share-list">
            {orderedShares.map((s, i) => (
              <li key={s.companyName}>
                <span className="cp-share-dot" style={{ background: PIE_COLORS[i % PIE_COLORS.length] }} />
                <span>{s.companyName}</span>
                <b>{s.marketSharePct}%</b>
              </li>
            ))}
          </ul>
        </div>
      </div>
      <div className="cp-panel">
        <p className="cp-panel-title">主要企业签约/订单容量（{barUnit}）</p>
        <LazyChart
          height={280}
          option={{
            tooltip: { trigger: 'axis' },
            legend: { bottom: 0, textStyle: { fontSize: 12 } },
            grid: { left: 34, right: 40, top: 34, bottom: 40 },
            xAxis: { type: 'category', data: orderedShipments.map((s) => s.companyName), axisTick: { show: false } },
            // 纵轴自适应（细分数值远小于总体，写死上限会压扁图形）
            yAxis: [{ type: 'value' }],
            series: [
              {
                name: `签约/订单容量（${barUnit}）`,
                type: 'bar',
                barWidth: 20,
                itemStyle: { color: '#16a34a', borderRadius: [3, 3, 0, 0] },
                label: { show: true, position: 'top', color: '#14532d', fontSize: 11 },
                data: barData,
              },
            ],
          }}
        />
      </div>
    </div>
  );
}
