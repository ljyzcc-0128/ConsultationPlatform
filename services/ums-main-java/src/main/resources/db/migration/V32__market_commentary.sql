-- ============================================================
-- V32 卓创正文文章级文本（点评/关键因素/趋势预判）
-- 依据：早间提示正文含「2. 影响当期市场价格变化的关键因素」「3. 趋势预判」两块
--   结构化文本，原链路只解析价格表、正文文本被丢弃（entry.raw 不落库）。
-- 变更范围：新增 cp_market_commentary，按 (series_code, comment_date, region) 幂等，
--   保留每日历史。与既有权衡：不改动 cp_indicator_series / cp_indicator_point。
-- ============================================================

CREATE TABLE `cp_market_commentary` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `series_code` VARCHAR(64) NOT NULL COMMENT '指标序列编码（卓创如 sci99-n2-eastchina）',
  `comment_date` DATE NOT NULL COMMENT '文章/点评日期',
  `region` VARCHAR(32) NOT NULL DEFAULT '' COMMENT '适用区域（华东）',
  `summary` VARCHAR(500) DEFAULT NULL COMMENT '行情点评摘要（如「昨日液氮市场氛围一般，价格跌多涨少」）',
  `factors` TEXT COMMENT '影响当期市场价格变化的关键因素（供应/需求/市场心态及其他）',
  `trend` TEXT COMMENT '趋势预判（含调研比例）',
  `source_name` VARCHAR(64) DEFAULT NULL COMMENT '数据来源',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_series_date_region` (`series_code`, `comment_date`, `region`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='行情点评/趋势文本（卓创等正文文章级）';
