-- ============================================================
-- V4：分析中心四维度每日综述（BESS 情报规范 v2.0 文档 5.2）
-- 每日情报批次生成后，按四维度（政策与合规/市场规模与趋势/
-- 行业与竞品/项目与机会）聚合当日事件级 Insight，LLM 生成
-- 一段综述叙事；dimension + brief_date 唯一，重跑覆盖更新。
-- ============================================================
CREATE TABLE `cp_insight_dimension_brief` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `dimension`     VARCHAR(16)  NOT NULL COMMENT '维度键：policy/market/industry/project',
  `brief_date`    DATE         NOT NULL COMMENT '综述日期（生成日）',
  `content`       TEXT         NOT NULL COMMENT '综述正文（200-300字，AI 依事件列表生成）',
  `event_count`   INT          NOT NULL DEFAULT 0 COMMENT '该维度可发布情报总数',
  `p1_count`      INT          NOT NULL DEFAULT 0 COMMENT '其中 P1 数',
  `p2_count`      INT          NOT NULL DEFAULT 0 COMMENT '其中 P2 数',
  `p3_count`      INT          NOT NULL DEFAULT 0 COMMENT '其中 P3 数',
  `source_insights` JSON      NULL COMMENT '参与综述的 insight_id 列表（追溯）',
  `ai_model`      VARCHAR(64)  NULL COMMENT '生成模型',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_dimension_date` (`dimension`, `brief_date`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '分析中心四维度每日综述';
