-- ============================================================
-- V28：产品对标表补充「报价」维度（竞品价格对标）
-- price_per_wh：单价（元/Wh），仅当资讯正文明确出现单价/报价时由 AI 抽取落库；
-- price_note：价格口径说明（直流侧/交流侧、系统集成/电芯、含税等）。
-- 未提及报价时两列为 NULL，前端按覆盖率做占位，不造假数据。
-- 注意：MySQL ADD COLUMN 语法 COMMENT 必须位于 AFTER 之前（V16 踩坑）。
-- ============================================================

ALTER TABLE `cp_product_spec`
  ADD COLUMN `price_per_wh` DECIMAL(10,4) NULL
    COMMENT '报价（元/Wh，仅资讯明确提及单价时抽取）' AFTER `efficiency_pct`;

ALTER TABLE `cp_product_spec`
  ADD COLUMN `price_note` VARCHAR(255) NULL
    COMMENT '价格口径说明（直流侧/交流侧、系统集成/电芯、含税等）' AFTER `price_per_wh`;
