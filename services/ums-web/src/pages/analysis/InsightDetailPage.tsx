import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Collapse } from 'antd';
import { RobotOutlined } from '@ant-design/icons';
import { LazyChart } from '../../components/LazyChart';
import { EmptyState } from '../../components/EmptyState';
import { fetchInsightDetail, type InsightDetail } from '../../api/insight';
import { getErrorMessage } from '../../api/client';
import {
  CERTAINTY_LABELS,
  DIRECTION_META,
  DATA_TYPE_LABELS,
  NOVELTY_LABELS,
  POLICY_STATUS_LABELS,
  PROJECT_STATUS_LABELS,
  PUBLISH_STATUS_META,
  RELEVANCE_LABELS,
  VERIFICATION_LABELS,
  UNKNOWN_LABEL,
  importanceMeta,
  label,
} from '../../constants/insight';

/**
 * 事件情报详情页（A–I 模块，规范 BESS_Industry_Intelligence_IT V1.0 第 15 节）。
 * A 基础信息 / B 核心摘要 / C 关键内容 / D 实质性变化 / E 核心数据 /
 * F BESS影响 / G 政策演进 / H 待确认事项 / I 信息来源 + 原子事实证据追溯。
 */
export function InsightDetailPage({ insightId }: { insightId: string }) {
  const navigate = useNavigate();
  const [data, setData] = useState<InsightDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    fetchInsightDetail(insightId)
      .then((d) => { if (!cancelled) { setData(d); setError(null); } })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); })
      .finally(() => { if (!cancelled) setLoading(false); });
    return () => { cancelled = true; };
  }, [insightId]);

  if (loading) {
    return (
      <div style={{ display: 'flex', justifyContent: 'center', padding: 96 }}>
        <div className="ant-spin ant-spin-lg ant-spin-spinning"><span className="ant-spin-dot ant-spin-dot-spin"><i /><i /><i /><i /></span></div>
      </div>
    );
  }
  if (error) return <EmptyState title="情报加载失败" description={error} />;
  if (!data) return <EmptyState title="情报不存在" description="该情报可能已被移除或不可见。" />;

  const pub = data.publishStatus ? PUBLISH_STATUS_META[data.publishStatus] : null;
  const imp = importanceMeta(data.importance);

  return (
    <div className="insight-detail" data-testid="insight-detail">
      {/* A 基础信息 */}
      <div className="insight-detail-head">
        <button
          type="button"
          className="insight-back"
          onClick={() => {
            // 优先返回来源页（维度子页/咨询中心）；直接打开时回事件情报列表
            if (window.history.state?.idx > 0) navigate(-1);
            else navigate('/analysis/insights');
          }}
        >
          ← 返回
        </button>
        <h2>{data.title}</h2>
        {data.originalTitle && <p className="insight-original">{data.originalTitle}</p>}
        <div className="insight-detail-badges">
          <span className="insight-badge" style={{ background: `${imp.color}1a`, color: imp.color }}>
            {imp.label}
          </span>
          {data.relevance && <span className="insight-badge outline">BESS {label(RELEVANCE_LABELS, data.relevance)}</span>}
          {data.noveltyLevel && <span className="insight-badge outline">{label(NOVELTY_LABELS, data.noveltyLevel)}</span>}
          {pub && <span className="insight-badge outline" style={{ color: pub.color, borderColor: pub.color }} title={pub.note}>{pub.label}</span>}
          <span className="ai-tag"><RobotOutlined /> AI 生成 · 分析截面 {data.analysisAsOf?.slice(0, 10) ?? UNKNOWN_LABEL}</span>
        </div>
        {pub && data.publishStatus === 'REVIEW_REQUIRED' && data.reviewReasons.length > 0 && (
          <div className="insight-review-note" style={{ borderColor: pub.color }}>
            <b>待审核说明：</b>{data.reviewReasons.join('；')}
          </div>
        )}
        <div className="insight-meta-grid">
          <Meta label="区域" value={data.region ? `${data.region}${data.country ? ` · ${data.country}` : ''}` : null} />
          <Meta label="电力市场" value={data.market} />
          <Meta label="分类" value={data.category ? `${data.category}${data.subcategories.length ? `（${data.subcategories.join(' / ')}）` : ''}` : null} />
          <Meta label="事件日期" value={data.eventDate ?? UNKNOWN_LABEL} />
          <Meta label="原始发布" value={data.publicationDate ?? UNKNOWN_LABEL} />
          <Meta label="政策状态" value={data.policyStatus ? label(POLICY_STATUS_LABELS, data.policyStatus) : null} />
          <Meta label="项目状态" value={data.projectStatus ? label(PROJECT_STATUS_LABELS, data.projectStatus) : null} />
          <Meta label="应用场景" value={data.applicationScenarios.length ? data.applicationScenarios.join(' / ') : null} />
        </div>
      </div>

      {/* B 核心摘要 */}
      {data.summary && (
        <section className="insight-section">
          <h3>核心摘要</h3>
          <p className="insight-summary-text">{data.summary}</p>
        </section>
      )}

      {/* E 核心数据 */}
      {data.keyMetrics.length > 0 && (
        <section className="insight-section" data-testid="insight-metrics">
          <h3>核心数据</h3>
          <div className="insight-metrics-grid">
            {data.keyMetrics.map((m, i) => (
              <div className="insight-metric-card" key={i}>
                <div className="insight-metric-value">
                  <b>{m.comparator && m.comparator !== '' ? `${m.comparator} ` : ''}{m.value ?? UNKNOWN_LABEL}</b>
                  {m.unit && <small> {m.unit}</small>}
                  {m.currency && <small> {m.currency}</small>}
                </div>
                <div className="insight-metric-name">{m.metricName ?? UNKNOWN_LABEL}</div>
                {m.dataType && (
                  <span className={`insight-dtype ${m.dataType === 'CALCULATED' ? 'calc' : ''}`}>
                    {label(DATA_TYPE_LABELS, m.dataType)}
                  </span>
                )}
                <div className="insight-metric-defs">
                  {m.metricDefinition && <p><b>口径：</b>{m.metricDefinition}</p>}
                  {m.scope && <p><b>对象：</b>{m.scope}</p>}
                  {m.period && <p><b>期间：</b>{m.period}</p>}
                  {m.conditions && <p><b>条件：</b>{m.conditions}</p>}
                  {m.dataType === 'CALCULATED' && (
                    <p className="insight-formula">
                      <b>计算依据：</b>{m.formula ?? '公式未提供'}
                      {m.assumptions && <>（假设：{m.assumptions}）</>}
                      {m.inputFactIds && <>，输入事实 {m.inputFactIds}</>}
                    </p>
                  )}
                </div>
              </div>
            ))}
          </div>
          {metricsChartOption(data) && (
            <>
              <h4 className="insight-chart-title">
                同口径指标对比（{metricsChartUnit(data)}）
                {data.keyMetrics.some((m) => m.dataType === 'CALCULATED') && (
                  <small> · 含计算推导数据，非原文披露值</small>
                )}
              </h4>
              <LazyChart height={240} option={metricsChartOption(data)!} />
            </>
          )}
        </section>
      )}

      {/* C 关键内容 */}
      {data.keyDetails.length > 0 && (
        <section className="insight-section" data-testid="insight-key-details">
          <h3>关键内容</h3>
          <table className="insight-table">
            <thead><tr><th style={{ width: 180 }}>核心事项</th><th>具体要求 / 事实</th></tr></thead>
            <tbody>
              {data.keyDetails.map((d, i) => (
                <tr key={i}><td>{d.item}</td><td>{d.detail}</td></tr>
              ))}
            </tbody>
          </table>
        </section>
      )}

      {/* D 实质性变化 */}
      {data.changes && (
        <section className="insight-section">
          <h3>实质性变化</h3>
          <p className="insight-summary-text">{data.changes}</p>
        </section>
      )}

      {/* F BESS 影响 */}
      {data.bessImplications.length > 0 && (
        <section className="insight-section" data-testid="insight-implications">
          <h3>BESS 影响 <small className="insight-note">分析判断，非监管确认事实</small></h3>
          <div className="insight-implication-list">
            {data.bessImplications.map((im, i) => {
              const dir = im.impactDirection ? DIRECTION_META[im.impactDirection] : null;
              return (
                <div className="insight-implication" key={i}>
                  <div className="insight-implication-head">
                    <span className="insight-badge neutral">{im.dimension ?? '综合'}</span>
                    {im.applicationScenario && <span className="meta-tag">{im.applicationScenario}</span>}
                    {dir && <span className="insight-badge outline" style={{ color: dir.color, borderColor: dir.color }}>{dir.label}</span>}
                    {im.impactCertainty && <span className="insight-badge outline">{label(CERTAINTY_LABELS, im.impactCertainty)}</span>}
                  </div>
                  {im.analysis && <p>{im.analysis}</p>}
                  {im.mechanism && <p><b>作用机制：</b>{im.mechanism}</p>}
                  {(im.assumptions || im.limitations) && (
                    <p className="insight-implication-boundary">
                      {im.assumptions && <><b>前提：</b>{im.assumptions} </>}
                      {im.limitations && <><b>边界：</b>{im.limitations}</>}
                    </p>
                  )}
                </div>
              );
            })}
          </div>
        </section>
      )}

      {/* G 政策演进 */}
      {data.policyEvolution.length > 0 && (
        <section className="insight-section">
          <h3>政策演进 <small className="insight-note">已核实历史节点</small></h3>
          <ul className="insight-evolution">
            {data.policyEvolution.map((ev, i) => (
              <li key={i}>
                <span className="evolution-date">{ev.date ?? UNKNOWN_LABEL}</span>
                <span>{ev.event}</span>
              </li>
            ))}
          </ul>
        </section>
      )}

      {/* H 待确认事项 */}
      {data.openIssues.length > 0 && (
        <section className="insight-section" data-testid="insight-open-issues">
          <h3>待确认事项</h3>
          <ul className="insight-open-issues">
            {data.openIssues.map((issue, i) => <li key={i}>{issue}</li>)}
          </ul>
        </section>
      )}

      {/* I 信息来源 */}
      {data.sources.length > 0 && (
        <section className="insight-section" data-testid="insight-sources">
          <h3>信息来源</h3>
          <div className="insight-sources">
            {data.sources.map((s, i) => (
              <div className="insight-source" key={i}>
                <div className="insight-source-head">
                  <span className="insight-badge neutral">{s.sourceType ?? '来源'}</span>
                  <b>{s.publisher ?? UNKNOWN_LABEL}</b>
                  {s.publicationDate && <span>{s.publicationDate}</span>}
                </div>
                <div className="insight-source-title">{s.title}</div>
                {s.documentNumber && <div className="insight-source-doc">文件编号：{s.documentNumber}</div>}
                {s.url && (
                  <a href={s.url} target="_blank" rel="noreferrer" className="insight-source-link">查看原文 ↗</a>
                )}
              </div>
            ))}
          </div>
        </section>
      )}

      {/* 证据追溯（原子事实） */}
      {data.atomicFacts.length > 0 && (
        <section className="insight-section" data-testid="insight-facts">
          <Collapse
            ghost
            items={[{
              key: 'facts',
              label: <b>证据追溯 · 原子事实（{data.atomicFacts.length} 项）</b>,
              children: (
                <table className="insight-table insight-facts-table">
                  <thead>
                    <tr>
                      <th style={{ width: 64 }}>事实ID</th>
                      <th>关键事实（可独立核查表述）</th>
                      <th style={{ width: 90 }}>数据性质</th>
                      <th style={{ width: 130 }}>验证状态</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.atomicFacts.map((f, i) => (
                      <tr key={i} className={f.criticality === 'CRITICAL' ? 'fact-critical' : undefined}>
                        <td>{f.factId}</td>
                        <td>
                          {f.claim}
                          {f.conditions && <small className="fact-cond">（条件：{f.conditions}）</small>}
                        </td>
                        <td>{f.factType ? label(DATA_TYPE_LABELS, f.factType) : UNKNOWN_LABEL}</td>
                        <td>{f.verificationStatus ? label(VERIFICATION_LABELS, f.verificationStatus) : UNKNOWN_LABEL}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              ),
            }]}
          />
        </section>
      )}

      {/* 底部：关联原始资讯 */}
      <div className="insight-detail-foot">
        {/* 主来源跳转：优先 primarySourceNewsId（事件级归并后按信源可信度排级选择），回退 newsId */}
        <Link to={`/news/${data.primarySourceNewsId ?? data.newsId}`} className="insight-source-link">查看来源资讯原文 →</Link>
      </div>
    </div>
  );
}

function Meta({ label: name, value }: { label: string; value: string | null }) {
  return (
    <div className="insight-meta-item">
      <small>{name}</small>
      <span>{value ?? UNKNOWN_LABEL}</span>
    </div>
  );
}

/* ---------------- 核心数据同口径对比图（≥2 个同单位数值指标才生成） ---------------- */

interface NumericMetric { name: string; value: number; calculated: boolean }

function numericMetrics(data: InsightDetail): Map<string, NumericMetric[]> {
  const byUnit = new Map<string, NumericMetric[]>();
  for (const m of data.keyMetrics) {
    const raw = (m.value ?? '').replace(/,/g, '').trim();
    const num = Number(raw);
    if (!m.unit || raw === '' || !Number.isFinite(num)) continue;
    const list = byUnit.get(m.unit) ?? [];
    list.push({ name: m.metricName ?? UNKNOWN_LABEL, value: num, calculated: m.dataType === 'CALCULATED' });
    byUnit.set(m.unit, list);
  }
  return byUnit;
}

function metricsChartUnit(data: InsightDetail): string | null {
  let best: [string, NumericMetric[]] | null = null;
  for (const entry of numericMetrics(data)) {
    if (entry[1].length >= 2 && (!best || entry[1].length > best[1].length)) best = entry;
  }
  return best ? best[0] : null;
}

function metricsChartOption(data: InsightDetail): Record<string, unknown> | null {
  const unit = metricsChartUnit(data);
  if (!unit) return null;
  const metrics = numericMetrics(data).get(unit)!;
  const axis = {
    axisLine: { show: false },
    axisTick: { show: false },
    splitLine: { show: false },
  };
  return {
    grid: { left: 120, right: 40, top: 8, bottom: 24 },
    tooltip: { trigger: 'axis' as const },
    xAxis: { type: 'value' as const, ...axis },
    yAxis: { type: 'category' as const, inverse: true, data: metrics.map((m) => m.name), ...axis },
    series: [{
      type: 'bar',
      data: metrics.map((m) => ({
        value: m.value,
        itemStyle: { color: m.calculated ? '#7c5cd6' : '#2f6bff', borderRadius: [0, 4, 4, 0] },
      })),
      barWidth: 16,
      label: { show: true, position: 'right' as const, fontSize: 11 },
    }],
  };
}
