-- ============================================================
-- V3：BESS 行业情报（AI 实质性分析，规范 BESS_Industry_Intelligence_IT V1.0）
-- 以独立事件为核心的 Insight 存量库：对 cp_news 已采集资讯按
-- 「原子事实提取 → 事实核查 → 实质性分析 → BESS 影响 → 发布控制」
-- 生成结构化情报（A–I 模块），JSON 列存 A–I 结构化内容，
-- 标量列存检索/聚合字段（重要度/相关性/政策状态/区域/日期）。
-- 一期一篇文章生成一条情报（取文中最具实质价值的单一事件），
-- news_id 唯一约束保证幂等；NO_PUBLISH 行仅归档，列表接口默认过滤。
-- ============================================================
CREATE TABLE `cp_industry_insight` (
  `id`                    BIGINT        NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `insight_id`            CHAR(36)      NOT NULL COMMENT '情报业务ID（UUID，后端生成）',
  `news_id`               CHAR(36)      NOT NULL COMMENT '来源资讯 article_id（一期1:1）',
  `title`                 VARCHAR(512)  NOT NULL COMMENT 'A 中文标题（体现核心实质）',
  `original_title`        VARCHAR(512)  NULL COMMENT 'A 英文/原文官方名称',
  `region`                VARCHAR(64)   NULL COMMENT 'A 全球区域（中国/北美/欧洲/亚太/中东/拉美等）',
  `country`               VARCHAR(64)   NULL COMMENT 'A 国家及细分地区',
  `market`                VARCHAR(128)  NULL COMMENT 'A 电力市场（如 PJM/山东现货）',
  `category`              VARCHAR(64)   NULL COMMENT 'A 一级分类（政策与监管/电力市场与商业模式/市场规模与需求/项目与招投标/技术与产品/竞争格局与供应链/ESG与合规）',
  `subcategories`         TEXT          NULL COMMENT 'A 二级标签 JSON 数组',
  `event_date`            DATE          NULL COMMENT 'A 事件日期（实际发生时间，非新闻发布时间）',
  `publication_date`      DATE          NULL COMMENT 'A 原始发布日期',
  `policy_status`         VARCHAR(32)   NULL COMMENT 'A 政策状态枚举（Proposed/Draft/…/Effective/…）',
  `project_status`        VARCHAR(32)   NULL COMMENT 'A 项目状态枚举（Planned/Tender Open/Awarded/…）',
  `relevance`             VARCHAR(8)    NULL COMMENT 'A BESS相关性 R0-R3',
  `importance`            VARCHAR(4)    NULL COMMENT 'A 重要度 P1/P2/P3',
  `novelty_level`         VARCHAR(4)    NULL COMMENT 'A 信息增量 N0-N3',
  `application_scenarios` TEXT          NULL COMMENT 'A 应用场景 JSON 数组',
  `summary`               TEXT          NULL COMMENT 'B 核心摘要（100-200字，事实为主）',
  `key_details`            TEXT          NULL COMMENT 'C 关键内容 JSON：[{item,detail}]',
  `changes`               TEXT          NULL COMMENT 'D 实质性变化（新增/修订/取消/未变）',
  `key_metrics`           TEXT          NULL COMMENT 'E 核心数据 JSON：KeyMetric 对象数组',
  `bess_implications`     TEXT          NULL COMMENT 'F BESS影响 JSON：Implication 对象数组',
  `policy_evolution`      TEXT          NULL COMMENT 'G 政策演进 JSON：[{date,event}]',
  `open_issues`           TEXT          NULL COMMENT 'H 待确认事项 JSON 字符串数组',
  `sources`               TEXT          NULL COMMENT 'I 信息来源 JSON：Source 对象数组',
  `atomic_facts`          TEXT          NULL COMMENT '原子事实 JSON：AtomicFact 对象数组（证据追溯）',
  `publish_status`        VARCHAR(32)   NOT NULL DEFAULT 'REVIEW_REQUIRED' COMMENT '发布控制：READY/READY_WITH_LIMITATIONS/REVIEW_REQUIRED/NO_PUBLISH',
  `review_reasons`        TEXT          NULL COMMENT '待审核原因 JSON 字符串数组',
  `analysis_as_of`        DATETIME      NULL COMMENT '分析时间截面',
  `ai_model`              VARCHAR(64)   NULL COMMENT '生成模型（溯源）',
  `gen_status`            VARCHAR(16)   NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS/FAILED（FAILED 仅归档不展示）',
  `error_summary`         VARCHAR(512)  NULL COMMENT '失败原因摘要',
  `created_at`            DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`            DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_insight_id` (`insight_id`),
  UNIQUE KEY `uk_news_id` (`news_id`),
  KEY `idx_event_date` (`event_date`),
  KEY `idx_importance` (`importance`),
  KEY `idx_policy_status` (`policy_status`),
  KEY `idx_category` (`category`),
  KEY `idx_region` (`region`),
  KEY `idx_publish_status` (`publish_status`),
  CONSTRAINT `fk_insight_news` FOREIGN KEY (`news_id`)
    REFERENCES `cp_news` (`article_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='BESS行业情报（AI实质性分析）';
