import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Select, Spin } from 'antd';
import { RobotOutlined, SafetyCertificateOutlined, LineChartOutlined, ShopOutlined, CarryOutOutlined } from '@ant-design/icons';
import { EmptyState } from '../../components/EmptyState';
import { fetchDailyBrief, type DailyBriefData, type DailyBriefItem } from '../../api/analysisHome';
import { fetchNews, type NewsItem } from '../../api/news';
import { getErrorMessage } from '../../api/client';

/**
 * 产业态势研判 · 完整报告页（首页"查看完整研判"落地页）。
 * ① 今日全维度研判卡（综述/关键洞察/关注项/依据条数）② 研判依据溯源（当日情报列表）
 * ③ 历史研判回溯（日期切换）④ 生成信息（模型/时间/失败原因透明化）。
 */
const DIM_META: Record<string, { color: string; icon: React.ReactNode }> = {
  '市场规模与趋势': { color: '#0d9488', icon: <LineChartOutlined /> },
  '行业与竞品': { color: '#7c3aed', icon: <ShopOutlined /> },
  '项目与机会': { color: '#f59e0b', icon: <CarryOutOutlined /> },
  '政策与合规': { color: '#2563eb', icon: <SafetyCertificateOutlined /> },
};
const dimMeta = (d: string) => DIM_META[d] ?? { color: '#64748b', icon: <RobotOutlined /> };

export function AnalysisDailyBriefPage() {
  const navigate = useNavigate();
  const [data, setData] = useState<DailyBriefData | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [evidence, setEvidence] = useState<NewsItem[] | null>(null);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    fetchDailyBrief()
      .then((d) => { if (!cancelled) { setData(d); setError(null); } })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); })
      .finally(() => { if (!cancelled) setLoading(false); });
    return () => { cancelled = true; };
  }, []);

  // 研判依据：当日资讯列表（研判的真实输入，按统计日 publish_date 过滤）
  useEffect(() => {
    if (!data?.statDate) return;
    let cancelled = false;
    fetchNews({ date: data.statDate, limit: 12 })
      .then((p) => { if (!cancelled) setEvidence(p.items); })
      .catch(() => { if (!cancelled) setEvidence(null); });
    return () => { cancelled = true; };
  }, [data?.statDate]);

  const switchDate = (date: string) => {
    let cancelled = false;
    setLoading(true);
    setEvidence(null);
    fetchDailyBrief(date)
      .then((d) => { if (!cancelled) { setData(d); setError(null); } })
      .catch((e) => { if (!cancelled) setError(getErrorMessage(e)); })
      .finally(() => { if (!cancelled) setLoading(false); });
    return () => { cancelled = true; };
  };

  if (loading) return <div style={{ display: 'flex', justifyContent: 'center', padding: 96 }}><Spin size="large" /></div>;
  if (error) return <EmptyState title="研判加载失败" description={error} />;
  if (!data || data.briefs.length === 0) {
    return <EmptyState title="暂无 AI 产业态势研判" description="每日情报批次生成后展示，可稍后再试。" />;
  }

  const latest = data.briefs[0];
  const successCount = data.briefs.filter((b) => b.status === 'SUCCESS').length;

  return (
    <div data-testid="daily-brief" style={{ maxWidth: 1080, margin: '0 auto', padding: '24px 20px 48px' }}>
      {/* 页头：标题 + 日期回溯切换 */}
      <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: 14, marginBottom: 6 }}>
        <h2 style={{ fontSize: 22, margin: 0 }}>产业态势研判 · 完整报告</h2>
        <span className="ai-tag"><RobotOutlined /> AI 生成</span>
        <span style={{ flex: 1 }} />
        {data.availableDates.length > 1 && (
          <Select
            size="small"
            value={data.statDate ?? undefined}
            style={{ width: 150 }}
            onChange={(v) => switchDate(v)}
            options={data.availableDates.map((d) => ({ value: d, label: d }))}
          />
        )}
      </div>
      <p style={{ fontSize: 13, color: '#64748b', margin: '0 0 20px' }}>
        统计日 {data.statDate} · 基于 {successCount}/{data.briefs.length} 个维度当日新闻批次生成 · 支持切换日期回溯历史研判
      </p>

      {/* ① 全维度研判卡 */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(320px, 1fr))', gap: 16 }}>
        {data.briefs.map((b) => <BriefCard key={b.dimension} brief={b} />)}
      </div>

      {/* ② 研判依据溯源（当日资讯，即研判的真实输入） */}
      {evidence && evidence.length > 0 && (
        <section style={{ marginTop: 28 }}>
          <h3 style={{ fontSize: 16, marginBottom: 4 }}>研判依据（当日资讯）</h3>
          <p style={{ fontSize: 12.5, color: '#94a3b8', margin: '0 0 12px' }}>
            以上研判由统计日 {data.statDate} 采集的 {evidence.length} 条资讯综合分析得出，点击查看资讯原文与 AI 分析。
          </p>
          <div style={{ background: '#fff', border: '1px solid #e8edf3', borderRadius: 12, overflow: 'hidden' }}>
            {evidence.map((it, i) => (
              <button
                key={it.articleId}
                type="button"
                onClick={() => navigate(`/news/${it.articleId}`)}
                style={{ display: 'flex', alignItems: 'center', gap: 10, width: '100%', textAlign: 'left',
                  padding: '12px 16px', background: 'none', border: 0,
                  borderBottom: i < evidence.length - 1 ? '1px solid #f1f5f9' : 'none',
                  cursor: 'pointer' }}
              >
                <span style={{ flex: 1, fontSize: 13.5, color: '#1e293b', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                  {it.title}
                </span>
                <span style={{ fontSize: 12, color: '#94a3b8', flexShrink: 0 }}>{it.sourceName ?? ''}</span>
                <span style={{ fontSize: 12, color: '#94a3b8', flexShrink: 0 }}>{it.publishDate}</span>
              </button>
            ))}
          </div>
        </section>
      )}

      {/* ④ 生成信息（透明化） */}
      <footer style={{ marginTop: 24, fontSize: 12, color: '#94a3b8', lineHeight: 1.9 }}>
        生成模型：{latest.aiModel ?? '-'} · 生成时间：{latest.generatedAt?.replace('T', ' ').slice(0, 19) ?? '-'} ·
        研判由 AI 基于当日资讯自动生成，仅供决策参考。
      </footer>
    </div>
  );
}

/** 单维度研判卡：综述全文 + 关键洞察 + 关注项 + 依据条数；FAILED 展示失败原因 */
function BriefCard({ brief }: { brief: DailyBriefItem }) {
  const meta = dimMeta(brief.dimension);
  const failed = brief.status === 'FAILED';
  return (
    <div style={{ background: '#fff', border: '1px solid #e8edf3', borderRadius: 14, padding: '18px 20px', boxShadow: '0 1px 3px rgba(15,23,42,.05)' }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 10 }}>
        <span style={{ width: 28, height: 28, borderRadius: 8, background: `${meta.color}1a`, color: meta.color,
          display: 'inline-flex', alignItems: 'center', justifyContent: 'center', fontSize: 14 }}>{meta.icon}</span>
        <h3 style={{ fontSize: 15.5, margin: 0, flex: 1 }}>{brief.dimension}</h3>
        {brief.newsCount != null && !failed && (
          <span className="insight-badge outline">依据 {brief.newsCount} 条资讯</span>
        )}
        {failed && <span className="insight-badge" style={{ background: '#fee2e2', color: '#e5484d' }}>生成失败</span>}
      </div>

      {failed ? (
        <p style={{ fontSize: 13, color: '#e5484d', margin: 0, lineHeight: 1.8 }}>
          本维度今日研判未能生成{(brief.errorSummary ? `：${brief.errorSummary}` : '，请稍后重试或联系管理员查看任务日志。')}
        </p>
      ) : (
        <>
          <p style={{ fontSize: 14, lineHeight: 1.85, color: '#1e293b', margin: '0 0 12px' }}>{brief.summary}</p>

          {/* 态势判断：分析师式结论（方向 + 依据） */}
          {brief.judgment && (
            <div style={{ borderLeft: `3px solid ${meta.color}`, background: `${meta.color}0d`,
              borderRadius: '0 8px 8px 0', padding: '10px 14px', marginBottom: 12 }}>
              <div style={{ fontSize: 12, color: meta.color, fontWeight: 600, marginBottom: 4 }}>态势判断</div>
              <p style={{ fontSize: 13.5, lineHeight: 1.8, color: '#1e293b', margin: 0 }}>{brief.judgment}</p>
            </div>
          )}

          {brief.keyInsights && brief.keyInsights.length > 0 && (
            <>
              <div style={{ fontSize: 12.5, color: '#94a3b8', marginBottom: 6 }}>关键洞察</div>
              <ul style={{ margin: 0, padding: 0, listStyle: 'none' }}>
                {brief.keyInsights.map((k, i) => (
                  <li key={i} style={{ display: 'flex', gap: 8, fontSize: 13.5, color: '#334155', lineHeight: 1.8, marginBottom: 6 }}>
                    <span style={{ color: meta.color, flexShrink: 0 }}>◆</span>{k}
                  </li>
                ))}
              </ul>
            </>
          )}
          {brief.focusItems && brief.focusItems.length > 0 && (
            <>
              <div style={{ fontSize: 12.5, color: '#94a3b8', margin: '12px 0 6px' }}>重点关注项</div>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }}>
                {brief.focusItems.map((f, i) => (
                  <span key={i} className="insight-badge" style={{ background: `${meta.color}14`, color: meta.color }}>{f}</span>
                ))}
              </div>
            </>
          )}

          {/* 行动建议：下一步做什么、方向是什么 */}
          {brief.actions && brief.actions.length > 0 && (
            <>
              <div style={{ fontSize: 12.5, color: '#94a3b8', margin: '14px 0 6px' }}>下一步建议</div>
              <ol style={{ margin: 0, paddingLeft: 20 }}>
                {brief.actions.map((a, i) => (
                  <li key={i} style={{ fontSize: 13.5, color: '#1e293b', lineHeight: 1.8, marginBottom: 6 }}>{a}</li>
                ))}
              </ol>
            </>
          )}
        </>
      )}
    </div>
  );
}
