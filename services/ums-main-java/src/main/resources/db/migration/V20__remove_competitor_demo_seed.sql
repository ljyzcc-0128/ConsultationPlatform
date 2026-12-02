-- 竞品页改由「信源真实数据」驱动：清理历史演示种子（is_demo=1）。
--
-- 背景：V9__competitor.sql / V17__competitor_segment_seed.sql / V19 曾以演示口径
-- （is_demo=1）种入竞对事件、份额与产品规格，用于页面占位。现竞品页全部数据
-- 来自数据库中的信源数据（cp_news → AI 抽取 → cp_competitor_event）与真实统计，
-- 不再需要种子数据，故在既有环境中清理演示行。
--
-- 保留 cp_competitor：它是关注名单（客户配置）且是真实事件的外键主体，
-- 不属演示数据范畴；此处仅清理演示口径的事件 / 份额 / 产品规格。
DELETE FROM cp_competitor_event WHERE is_demo = 1;
DELETE FROM cp_shipment_stat   WHERE is_demo = 1;
DELETE FROM cp_product_spec    WHERE is_demo = 1;
