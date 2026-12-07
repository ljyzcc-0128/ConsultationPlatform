-- ============================================================
-- V27：分析中心卡片级 AI 分析与预测（cp_analysis_insight）
-- 市场规模与趋势页 / 行业与竞品页的「AI 分析 / 预测卡」数据源。
-- 离线生成（XXL-JOB analysisInsightJob / 管理端手动触发）：
--   1) 取页面同口径聚合（市场页 90d / 竞品页 30d 事件容量聚合）；
--   2) 逐卡片调用 LLM（LlmAdapter.structured）生成卡片级研判并落库；
--   3) 查询侧只读最近一次成功记录（零 LLM / 零 tokens，页面直接复用）。
-- card_key 取值：
--   market_trend                市场趋势研判
--   market_forecast             市场规模预测
--   market_kpi_annotation       KPI 口径标注
--   competitor_landscape        竞争格局研判
--   competitor_card_annotation  竞对卡口径标注
-- stat_date = 生成时刻的 MAX(cp_news.publish_date)；
-- input_digest = 输入聚合指纹 SHA-256（输入未变则跳过，不重复消耗 tokens）；
-- 唯一键 (card_key, stat_date) 保证同日重跑幂等。
-- ============================================================
CREATE TABLE `cp_analysis_insight` (
  `id`               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `card_key`         VARCHAR(64)  NOT NULL COMMENT '卡片标识：market_trend/market_forecast/market_kpi_annotation/competitor_landscape/competitor_card_annotation',
  `stat_date`        DATE         NOT NULL COMMENT '数据基准日（生成时刻的最新 publish_date）',
  `headline`         VARCHAR(128) NULL COMMENT '卡片标题（一句话结论）',
  `judgment`         VARCHAR(255) NULL COMMENT '核心研判（一句话方向性结论）',
  `analysis`         TEXT         NULL COMMENT '分析正文（120-300 字中文，分析师结论而非内容复述）',
  `forecast_json`    JSON         NULL COMMENT '预测结构 {horizon,items[{metric,direction,point,unit,range,confidence,basis}],scenarios[{name,desc,trigger}]}',
  `drivers_json`     JSON         NULL COMMENT '驱动因素（字符串数组）',
  `risks_json`       JSON         NULL COMMENT '风险提示（字符串数组）',
  `actions_json`     JSON         NULL COMMENT '建议动作（字符串数组）',
  `annotations_json` JSON         NULL COMMENT '口径标注 [{key,text}]（KPI/竞对卡口径说明）',
  `input_digest`     CHAR(64)     NULL COMMENT '输入聚合指纹 SHA-256（缓存命中判据）',
  `ai_model`         VARCHAR(64)  NULL COMMENT '生成模型（溯源，与 cp_news_analysis.ai_model 同口径）',
  `status`           VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS/FAILED（FAILED 行下次任务自动重试）',
  `error_summary`    VARCHAR(512) NULL COMMENT '失败原因摘要（截断 500 字符入库）',
  `generated_at`     DATETIME     NULL COMMENT '最近一次成功生成时间UTC',
  `created_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_card_date` (`card_key`, `stat_date`),
  KEY `idx_card_date` (`card_key`, `stat_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分析中心卡片级 AI 分析与预测';
