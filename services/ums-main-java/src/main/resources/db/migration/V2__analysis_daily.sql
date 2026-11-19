-- ============================================================
-- V2：分析中心维度每日 AI 综述（cp_analysis_daily）
-- 每日定时任务（XXL-JOB dimensionBriefJob / 管理端手动触发）基于最新
-- publish_date 当日新闻（含 cp_news_analysis AI 字段）按维度生成综述，
-- 前端四个维度看板动态展示（GET /api/v1/analysis/dimension/* 内嵌返回）。
-- stat_date = 生成时刻的 MAX(cp_news.publish_date)；
-- source_digest = 输入资讯 articleId 集合的 SHA-256（同日数据变化检测：
-- 任务重跑时输入未变则跳过，不重复消耗 tokens）。
-- ============================================================
CREATE TABLE `cp_analysis_daily` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `stat_date`     DATE         NOT NULL COMMENT '统计日（生成时的最新 publish_date）',
  `dimension`     VARCHAR(32)  NOT NULL COMMENT '维度：政策与合规/市场规模与趋势/行业与竞品/项目与机会',
  `summary`       TEXT         NULL COMMENT '维度导语（AI 生成，120-200 字中文）',
  `key_insights`  TEXT         NULL COMMENT '关键洞察（JSON 字符串数组，3-5 条）',
  `focus_items`   TEXT         NULL COMMENT '重点关注项（JSON 字符串数组，3-4 条，站内搜索关键词短语）',
  `news_count`    INT          NOT NULL DEFAULT 0 COMMENT '生成时该维度当日资讯条数',
  `source_digest` CHAR(64)     NULL COMMENT '输入资讯 articleId 集合 SHA-256（缓存命中判据）',
  `status`        VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS/FAILED（FAILED 行下次任务自动重试）',
  `ai_model`      VARCHAR(64)  NULL COMMENT '生成模型（溯源，与 cp_news_analysis.ai_model 同口径）',
  `error_summary` VARCHAR(512) NULL COMMENT '失败原因摘要（截断 500 字符入库）',
  `generated_at`  DATETIME     NULL COMMENT '最近一次成功生成时间UTC',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_date_dimension` (`stat_date`, `dimension`),
  KEY `idx_dimension_date` (`dimension`, `stat_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='分析中心维度每日 AI 综述';
