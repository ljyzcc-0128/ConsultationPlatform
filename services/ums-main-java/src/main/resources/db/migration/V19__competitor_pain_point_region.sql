-- ============================================================
-- V19：竞品页「深化对标」与「区域下沉」数据层补充
-- 1) cp_product_spec.pain_point：产品解决的客户痛点（对标分析「解决痛点」列）。
-- 2) cp_shipment_stat.region：统计口径区域（欧洲/澳洲等）。
--    分层机制：动态/事件类数据自动抓取；份额/出货/产品参数为半自动或人工季度录入。
--    区域维度按「分层下沉」处理——有区域统计行时按区域展示，无数据的区域留空，
--    前端回退全球口径（region IS NULL 行）。
-- 注意：MySQL ADD COLUMN 语法 COMMENT 必须位于 AFTER 之前（V16 踩坑）。
-- ============================================================

-- 1. 产品对标补充「解决痛点」列
ALTER TABLE `cp_product_spec`
  ADD COLUMN `pain_point` VARCHAR(255) NULL
    COMMENT '产品解决的客户痛点（对标分析展示）' AFTER `core_selling_point`;

-- 演示数据补充解决痛点（is_demo=1 口径）
UPDATE `cp_product_spec` SET `pain_point` = '海外大储项目交付周期长、系统长期衰减难管控'
WHERE `product_name` = 'EnerC+';

UPDATE `cp_product_spec` SET `pain_point` = '电站集成环节多、交付与运维责任分散'
WHERE `product_name` = 'PowerTitan 2.0';

UPDATE `cp_product_spec` SET `pain_point` = '大储电站占地大、热失控安全与运维成本高'
WHERE `product_name` = 'MC Cube';

UPDATE `cp_product_spec` SET `pain_point` = '北美并网与合规准入门槛高、认证周期长'
WHERE `product_name` = 'PowerStack';

UPDATE `cp_product_spec` SET `pain_point` = '工商业场地紧张、单柜能量密度与扩容能力不足'
WHERE `product_name` = 'PowerMerchant';

UPDATE `cp_product_spec` SET `pain_point` = '工商储电芯寿命短、与大储平台无法共用'
WHERE `product_name` = 'EnerOne';

UPDATE `cp_product_spec` SET `pain_point` = '工商业安装复杂、安全与占地难以兼顾'
WHERE `product_name` = 'MC Cube I';

UPDATE `cp_product_spec` SET `pain_point` = '工商储系统集成度低、光储充协同调度难'
WHERE `product_name` = 'SigenStore';

-- 2. 份额/出货统计补充「区域」列（当前无区域口径数据，留空=全球合计口径）
ALTER TABLE `cp_shipment_stat`
  ADD COLUMN `region` VARCHAR(64) NULL
    COMMENT '统计口径区域（欧洲/澳洲等）；NULL=全球合计口径' AFTER `segment`;
