-- ============================================================
-- V36：全面清理残留演示数据（分析中心两页改为每日信源真实数据驱动）
--
-- 背景：分析中心（市场规模与趋势 / 行业与竞品 / 首页总览）历史上以演示种子
-- （is_demo=1 / 演示口径序列 / 设计稿改写文案）占位。现改为仅展示每日信源
-- 爬取 + AI 抽取的真实数据，故清理全部残留演示行；真实数据爬齐前相应区块为空。
--
-- 说明：cp_competitor_event / cp_shipment_stat / cp_product_spec 的 is_demo=1
-- 已由 V20 清理，本迁移不重复。cp_competitor 的 5 家企业是事件抽取必需关注
-- 名单、也是真实事件外键主体，不删除，仅清 is_demo 标记转为真实配置。
-- ============================================================

-- 1. 项目与机会：演示项目（V10 种入 326 条）
DELETE FROM cp_project WHERE is_demo = 1;

-- 2. 机构预测表现：演示行（V10 / V11）
DELETE FROM cp_forecast_accuracy WHERE is_demo = 1;

-- 3. 增长信号序列：演示口径（V10 growth-*，无真实采集通道）
DELETE FROM cp_indicator_point  WHERE series_code IN ('growth-mena', 'growth-aidc', 'growth-cube');
DELETE FROM cp_indicator_series WHERE code IN ('growth-mena', 'growth-aidc', 'growth-cube');

-- 4. 碳酸锂行情：清除 V10 演示口径价格点；序列元数据为 V1 原材料目录种子，保留，
--    真实价格由原材料采集通道回填（lic-lc 同时服务原材料模块，不删元数据行）
DELETE FROM cp_indicator_point WHERE series_code = 'lic-lc';
UPDATE cp_indicator_series
   SET methodology_note = '电池级碳酸锂现货均价（周度）'
 WHERE code = 'lic-lc';

-- 5. AI 情报：被 V11/V12 改写为设计稿文案的演示行（原文不可恢复，删除待真实管道重采）
DELETE FROM cp_industry_insight
 WHERE (title = '多数机构预计近期锂价区间震荡')
    OR (title = '上游供给增量有限，库存处于中位')
    OR (title = '关注美国新增产能与下游排产变化')
    OR (title = '欧盟储能电池碳足迹要求进一步明确')
    OR (title = '美国储能税收抵免（ITC）细则更新');

-- 6. 竞对名单：清演示标记，5 家企业保留为真实关注名单（抽取与外键主体）
UPDATE cp_competitor SET is_demo = 0 WHERE is_demo = 1;

-- 7. 市场指标时序：确保无演示行（真实值由 /internal/ingest kind=market_metric 写入）
DELETE FROM cp_market_metric WHERE is_demo = 1;
