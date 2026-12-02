-- ============================================================
-- V18：产品对标表补充「产品类型」维度（与细分市场正交的筛选维度）
-- product_type：产品形态分类（集装箱系统/一体柜），由建档标注；
-- 业务方后续按模板增补产品时同步标注（数据获取方案·B 类·产品与技术对标表）。
-- 注意：MySQL ADD COLUMN 语法 COMMENT 必须位于 AFTER 之前（V16 踩坑）。
-- ============================================================

ALTER TABLE `cp_product_spec`
  ADD COLUMN `product_type` VARCHAR(16) NULL
    COMMENT '产品类型（产品形态）：集装箱系统/一体柜等，建档标注' AFTER `product_name`;

-- 演示数据标注：大储 4 行均为集装箱式系统；工商储 4 行均为一体柜/户外柜
UPDATE `cp_product_spec` SET `product_type` = '集装箱系统'
WHERE `segment` = '大储';

UPDATE `cp_product_spec` SET `product_type` = '一体柜'
WHERE `segment` = '工商储';
