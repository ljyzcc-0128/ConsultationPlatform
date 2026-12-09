-- ============================================================
-- V29：产品对标表补充「整体方案 / 价值定位」两维度（深度挖掘列表字段）
-- overall_solution：系统级整体解决方案（交付模式、集成范围、系统构成等）；
-- value_positioning：价值定位（目标市场/客户群与差异化价值主张）。
-- 均仅当资讯正文明确提及时由 AI 抽取落库，未提及为 NULL，前端占位不造假。
-- 注意：MySQL ADD COLUMN 语法 COMMENT 必须位于 AFTER 之前（V16 踩坑）。
-- ============================================================

ALTER TABLE `cp_product_spec`
  ADD COLUMN `overall_solution` VARCHAR(255) NULL
    COMMENT '整体解决方案（系统级方案/交付模式/集成范围等）' AFTER `core_selling_point`;

ALTER TABLE `cp_product_spec`
  ADD COLUMN `value_positioning` VARCHAR(255) NULL
    COMMENT '价值定位（目标市场/客户群与差异化价值主张）' AFTER `overall_solution`;
