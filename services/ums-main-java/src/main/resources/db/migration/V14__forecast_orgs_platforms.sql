-- ============================================================
-- V14：预测机构统一为数据平台（SMM / 广期所 / 卓创）
--   1. 机构预测表现表：高工研→广期所、中信证券→卓创
--      （按准确率降序即用户指定顺序：SMM 84.0 / 广期所 79.2 / 卓创 75.0）
--   2. 碳酸锂预测虚线数据源同步更名（图例显示"机构A/B/C预测"，取色按字典序）
-- ============================================================

UPDATE cp_forecast_accuracy SET org_name = '广期所' WHERE org_name = '高工研';
UPDATE cp_forecast_accuracy SET org_name = '卓创'   WHERE org_name = '中信证券';

UPDATE cp_indicator_point
SET org = '广期所'
WHERE series_code = 'lic-lc' AND value_type = 'FORECAST' AND org = '中信证券';

UPDATE cp_indicator_point
SET org = '卓创'
WHERE series_code = 'lic-lc' AND value_type = 'FORECAST' AND org = '高工研';
