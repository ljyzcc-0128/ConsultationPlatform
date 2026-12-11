-- ============================================================
-- V34 分析中心·市场指标追加溯源/幂等列 news_id
-- 依据：信源与供应链_20工作日排期.docx 行#13「报告/数据集→结构化指标 抽取通道(LLM)」D8–D12
-- 背景：cp_market_metric（V33）原仅 source_code/source_url 溯源；LLM 抽取通道需
--   ① 溯源到具体资讯（报告/数据集条目）② 按 news_id 判幂等（同一资讯只抽取一次，重复触发零 token）。
-- 说明：news_id 不进唯一键 uk_metric_identity——指标身份仍由
--   (信源, 指标, 区域, 细分, 期间, 是否预测) 决定；同一身份重复采集/重抽时按 upsert 覆盖，
--   news_id 以 COALESCE 保留已抽取值（爬虫直推为空时不覆盖已有的抽取溯源）。
-- 一次性迁移：Flyway 版本控制保证仅执行一次。
-- ============================================================

ALTER TABLE `cp_market_metric`
  ADD COLUMN `news_id` CHAR(36) NULL COMMENT '溯源资讯 article_id（LLM 抽取通道写入；爬虫直推为 NULL）' AFTER `source_url`,
  ADD KEY `idx_metric_news` (`news_id`);
