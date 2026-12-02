-- ============================================================
-- V12：修正 AI 观点与影响置顶三行的演示文案（V11 使用的 insight_id 有误）
-- 按当前库实际置顶行（竞争格局与供应链 READY，事件日最新三条）改写：
--   南方电网(2026-11-19) → 设计稿文案一；罗罗(2026-11-16) → 文案二；
--   亿维特(2026-11-12) → 文案三
-- ============================================================

UPDATE cp_industry_insight
SET title = '多数机构预计近期锂价区间震荡',
    summary = '多数机构预计近期（1个月）价格在 7.8-8.5 万元/吨区间震荡。'
WHERE insight_id = 'a48c4efb-ede4-41d1-a9c7-31fc7e81343e';

UPDATE cp_industry_insight
SET title = '上游供给增量有限，库存处于中位',
    summary = '上游供给增量有限，库存水平处于中位。'
WHERE insight_id = '71842cd6-801b-492b-a410-1683188cb81f';

UPDATE cp_industry_insight
SET title = '关注美国新增产能与下游排产变化',
    summary = '需关注美国新增产能释放及下游排产变化。'
WHERE insight_id = '7163e4f7-816d-47e9-9b83-f2ebd8c1881f';
