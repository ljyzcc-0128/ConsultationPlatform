-- ============================================================
-- V11：首页供应链动态贴合设计稿样例 + 对接原材料市场数据口径
-- 内容：
--   1. lic-lc 电池级碳酸锂（99.5%）：周度实际价格重铸（收口 7.85 万元/吨，
--      周环比 +2.4%、月环比 -3.6%，与设计稿一致）+ 预测机构调整为
--      SMM / 中信证券 / 高工研（图例色序 绿/蓝/橙 对齐设计稿机构 A/B/C）
--   2. cp_forecast_accuracy：机构预测表现对齐设计稿（SMM 看涨 21/4 84.0%，
--      高工研 看涨 19/5 79.2%，中信证券 看跌 18/6 75.0%）
--   3. 政策关键变化 / AI 观点与影响：改写现有置顶演示情报为设计稿文案
--   4. 核心竞对异动：三条 P1 演示事件文案对齐设计稿
-- 原材料市场（SMM / 卓创资讯 / 广期所）数据本就落在本表体系，首页直接复用；
-- 后续统一切换真实数据时仅需更新 cp_indicator_point / cp_industry_insight。
-- ============================================================

-- 1. lic-lc 序列元数据：名称带纯度、最新价与环比对齐设计稿
UPDATE cp_indicator_series
SET name = '电池级碳酸锂（99.5%）', latest_value = 7.8500, mom_change = 2.40
WHERE code = 'lic-lc';

-- 1.1 清空旧点（实际 + 预测），按新口径重铸
DELETE FROM cp_indicator_point WHERE series_code = 'lic-lc';

-- 1.2 近一年周度实际价格（万元/吨）：收口 7.85，前一周 7.665（周环比 +2.4%），
--     30 天前基点 2026-10-16 = 8.14（月环比 -3.6%）
INSERT INTO cp_indicator_point (`series_code`, `point_date`, `subject`, `value_type`, `org`, `value`) VALUES
  ('lic-lc', '2025-11-14', '', 'ACTUAL', '', 9.6000),
  ('lic-lc', '2025-11-21', '', 'ACTUAL', '', 9.5200),
  ('lic-lc', '2025-11-28', '', 'ACTUAL', '', 9.4500),
  ('lic-lc', '2025-12-05', '', 'ACTUAL', '', 9.3800),
  ('lic-lc', '2025-12-12', '', 'ACTUAL', '', 9.3000),
  ('lic-lc', '2025-12-19', '', 'ACTUAL', '', 9.2200),
  ('lic-lc', '2025-12-26', '', 'ACTUAL', '', 9.1500),
  ('lic-lc', '2026-01-02', '', 'ACTUAL', '', 9.0800),
  ('lic-lc', '2026-01-09', '', 'ACTUAL', '', 9.0000),
  ('lic-lc', '2026-01-16', '', 'ACTUAL', '', 8.9200),
  ('lic-lc', '2026-01-23', '', 'ACTUAL', '', 8.8500),
  ('lic-lc', '2026-01-30', '', 'ACTUAL', '', 8.7800),
  ('lic-lc', '2026-02-06', '', 'ACTUAL', '', 8.8500),
  ('lic-lc', '2026-02-13', '', 'ACTUAL', '', 8.9500),
  ('lic-lc', '2026-02-20', '', 'ACTUAL', '', 9.0500),
  ('lic-lc', '2026-02-27', '', 'ACTUAL', '', 8.9500),
  ('lic-lc', '2026-03-06', '', 'ACTUAL', '', 8.8500),
  ('lic-lc', '2026-03-13', '', 'ACTUAL', '', 8.7500),
  ('lic-lc', '2026-03-20', '', 'ACTUAL', '', 8.6800),
  ('lic-lc', '2026-03-27', '', 'ACTUAL', '', 8.6000),
  ('lic-lc', '2026-04-03', '', 'ACTUAL', '', 8.6800),
  ('lic-lc', '2026-04-10', '', 'ACTUAL', '', 8.5800),
  ('lic-lc', '2026-04-17', '', 'ACTUAL', '', 8.5000),
  ('lic-lc', '2026-04-24', '', 'ACTUAL', '', 8.4200),
  ('lic-lc', '2026-05-01', '', 'ACTUAL', '', 8.5000),
  ('lic-lc', '2026-05-08', '', 'ACTUAL', '', 8.4500),
  ('lic-lc', '2026-05-15', '', 'ACTUAL', '', 8.3800),
  ('lic-lc', '2026-05-22', '', 'ACTUAL', '', 8.4500),
  ('lic-lc', '2026-05-29', '', 'ACTUAL', '', 8.5200),
  ('lic-lc', '2026-06-05', '', 'ACTUAL', '', 8.5800),
  ('lic-lc', '2026-06-12', '', 'ACTUAL', '', 8.5000),
  ('lic-lc', '2026-06-19', '', 'ACTUAL', '', 8.4500),
  ('lic-lc', '2026-06-26', '', 'ACTUAL', '', 8.5200),
  ('lic-lc', '2026-07-03', '', 'ACTUAL', '', 8.6000),
  ('lic-lc', '2026-07-10', '', 'ACTUAL', '', 8.5500),
  ('lic-lc', '2026-07-17', '', 'ACTUAL', '', 8.6200),
  ('lic-lc', '2026-07-24', '', 'ACTUAL', '', 8.5500),
  ('lic-lc', '2026-07-31', '', 'ACTUAL', '', 8.4800),
  ('lic-lc', '2026-08-07', '', 'ACTUAL', '', 8.4200),
  ('lic-lc', '2026-08-14', '', 'ACTUAL', '', 8.4800),
  ('lic-lc', '2026-08-21', '', 'ACTUAL', '', 8.5500),
  ('lic-lc', '2026-08-28', '', 'ACTUAL', '', 8.4800),
  ('lic-lc', '2026-09-04', '', 'ACTUAL', '', 8.4200),
  ('lic-lc', '2026-09-11', '', 'ACTUAL', '', 8.3500),
  ('lic-lc', '2026-09-18', '', 'ACTUAL', '', 8.2800),
  ('lic-lc', '2026-09-25', '', 'ACTUAL', '', 8.3500),
  ('lic-lc', '2026-10-02', '', 'ACTUAL', '', 8.2800),
  ('lic-lc', '2026-10-09', '', 'ACTUAL', '', 8.2200),
  ('lic-lc', '2026-10-16', '', 'ACTUAL', '', 8.1400),
  ('lic-lc', '2026-10-23', '', 'ACTUAL', '', 8.0600),
  ('lic-lc', '2026-10-30', '', 'ACTUAL', '', 7.9800),
  ('lic-lc', '2026-11-06', '', 'ACTUAL', '', 7.8500),
  ('lic-lc', '2026-11-13', '', 'ACTUAL', '', 7.6650),
  ('lic-lc', '2026-11-20', '', 'ACTUAL', '', 7.8500);

-- 1.3 三机构月度预测（FORECAST，2026-12 → 2027-06）：
--     图例按机构名排序取色（绿=SMM 最乐观 / 蓝=中信证券 中性 / 橙=高工研 谨慎），
--     分歧带构成设计稿"机构预测区间"阴影
INSERT INTO cp_indicator_point (`series_code`, `point_date`, `subject`, `value_type`, `org`, `value`) VALUES
  ('lic-lc', '2026-12-01', '', 'FORECAST', 'SMM',      8.1000),
  ('lic-lc', '2027-01-01', '', 'FORECAST', 'SMM',      8.4500),
  ('lic-lc', '2027-02-01', '', 'FORECAST', 'SMM',      8.8000),
  ('lic-lc', '2027-03-01', '', 'FORECAST', 'SMM',      9.1000),
  ('lic-lc', '2027-04-01', '', 'FORECAST', 'SMM',      9.3000),
  ('lic-lc', '2027-05-01', '', 'FORECAST', 'SMM',      9.4000),
  ('lic-lc', '2027-06-01', '', 'FORECAST', 'SMM',      9.5000),
  ('lic-lc', '2026-12-01', '', 'FORECAST', '中信证券', 8.0500),
  ('lic-lc', '2027-01-01', '', 'FORECAST', '中信证券', 8.1500),
  ('lic-lc', '2027-02-01', '', 'FORECAST', '中信证券', 8.2800),
  ('lic-lc', '2027-03-01', '', 'FORECAST', '中信证券', 8.4000),
  ('lic-lc', '2027-04-01', '', 'FORECAST', '中信证券', 8.5000),
  ('lic-lc', '2027-05-01', '', 'FORECAST', '中信证券', 8.5800),
  ('lic-lc', '2027-06-01', '', 'FORECAST', '中信证券', 8.6500),
  ('lic-lc', '2026-12-01', '', 'FORECAST', '高工研',   8.0000),
  ('lic-lc', '2027-01-01', '', 'FORECAST', '高工研',   8.1000),
  ('lic-lc', '2027-02-01', '', 'FORECAST', '高工研',   8.2000),
  ('lic-lc', '2027-03-01', '', 'FORECAST', '高工研',   8.2800),
  ('lic-lc', '2027-04-01', '', 'FORECAST', '高工研',   8.3500),
  ('lic-lc', '2027-05-01', '', 'FORECAST', '高工研',   8.4000),
  ('lic-lc', '2027-06-01', '', 'FORECAST', '高工研',   8.4500);

-- 2. 机构预测表现：对齐设计稿（机构/观点/正错/准确率）
DELETE FROM cp_forecast_accuracy;
INSERT INTO cp_forecast_accuracy (`org_name`, `stance`, `correct_count`, `wrong_count`, `accuracy_pct`, `eval_period`, `is_demo`, `source_name`) VALUES
  ('SMM',      '看涨', 21, 4, 84.00, '近12个月', 1, '演示数据'),
  ('高工研',   '看涨', 19, 5, 79.20, '近12个月', 1, '演示数据'),
  ('中信证券', '看跌', 18, 6, 75.00, '近12个月', 1, '演示数据');

-- 3. 政策与合规·关键变化：改写现有置顶两条（news_id 有 FK 指向 cp_news，不能凭空插入）
--    顺序：欧盟（要求强化 P2，2030-01-02）在前，美国（重点变化 P1，2030-01-01）在后
UPDATE cp_industry_insight
SET title = '欧盟储能电池碳足迹要求进一步明确',
    summary = '影响碳足迹核算、系统认证与本地化布局',
    importance = 'P2', event_date = '2030-01-02'
WHERE insight_id = 'e44f3668-8750-4407-b4e4-0723f8b6975c';

UPDATE cp_industry_insight
SET title = '美国储能税收抵免（ITC）细则更新',
    summary = '明确独立储能与配储项目适用范围',
    importance = 'P1', event_date = '2030-01-01'
WHERE insight_id = 'c2d22eca-abd4-4b01-ac24-242839ebc4db';

-- 4. AI 观点与影响：改写现有置顶三条（竞争格局与供应链，事件日已为最新）
UPDATE cp_industry_insight
SET title = '多数机构预计近期锂价区间震荡',
    summary = '多数机构预计近期（1个月）价格在 7.8-8.5 万元/吨区间震荡。'
WHERE insight_id = 'a0e37395-d43b-4b09-9f64-f97f2449a59c';

UPDATE cp_industry_insight
SET title = '上游供给增量有限，库存处于中位',
    summary = '上游供给增量有限，库存水平处于中位。'
WHERE insight_id = 'b76774a9-9c3e-4e2e-8228-40c785c4572d';

UPDATE cp_industry_insight
SET title = '关注美国新增产能与下游排产变化',
    summary = '需关注美国新增产能释放及下游排产变化。'
WHERE insight_id = '26b64b1e-dba2-48ec-b824-9be3180221cb';

-- 5. 核心竞对异动：三条 P1 演示事件文案对齐设计稿（日期调整保证置顶顺序）
UPDATE cp_competitor_event
SET event_type = '产品迭代', title = '宁德时代发布新一代 6.25MWh 储能系统',
    summary = '发布新一代 6.25MWh 储能系统，系统效率提升至 89.5%', event_date = '2026-11-20'
WHERE id = 1;

UPDATE cp_competitor_event
SET title = '阳光电源中东储能订单持续放量',
    summary = '中东新增多个储能项目订单，强化本地化布局', event_date = '2026-11-18'
WHERE id = 9;

UPDATE cp_competitor_event
SET title = '比亚迪欧洲储能产能基地启动建设',
    summary = '欧洲储能产能基地启动建设，预计 2026 年投产', event_date = '2026-11-16'
WHERE id = 21;
