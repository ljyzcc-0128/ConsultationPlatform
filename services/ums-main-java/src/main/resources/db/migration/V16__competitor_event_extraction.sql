-- ============================================================
-- V16：竞对事件 AI 自动抽取管道（数据获取方案·A 类 AI 自动抽取逻辑）
-- cp_competitor_event 追加字段：
--   event_category  AI 抽取六类事件原类目（签约/订单/出货/新品/扩产/中标）
--   segment         细分市场自动归类（大储/工商储/户储，容量阈值规则优先）
--   region          事件所在区域（LLM 抽取）
--   confidence      LLM 抽取置信度 0-1（质量控制依据）
--   review_status   审核状态：PUBLISHED（已发布）/PENDING（低置信待人工确认）
-- 注意：MySQL ADD COLUMN 语法 COMMENT 必须位于 AFTER 之前。
-- 演示数据经 DEFAULT 'PUBLISHED' 自动归入已发布，查询侧无需兼容处理。
-- ============================================================

ALTER TABLE `cp_competitor_event`
  ADD COLUMN `event_category` VARCHAR(16) NULL
    COMMENT 'AI 抽取事件原类目：签约/订单/出货/新品/扩产/中标（event_type 为页面五类映射）' AFTER `event_type`,
  ADD COLUMN `segment` VARCHAR(8) NULL
    COMMENT '细分市场自动归类：大储（≥5MWh）/工商储（20-300kWh）/户储（<20kWh）；无容量按 LLM 上下文判断' AFTER `event_category`,
  ADD COLUMN `region` VARCHAR(64) NULL
    COMMENT '事件所在区域（LLM 抽取）' AFTER `segment`,
  ADD COLUMN `confidence` DECIMAL(4,3) NULL
    COMMENT 'LLM 抽取置信度 0-1' AFTER `region`,
  ADD COLUMN `review_status` VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED'
    COMMENT '审核状态：PUBLISHED（已发布）/PENDING（置信度低于阈值，待人工确认）' AFTER `confidence`,
  ADD KEY `idx_review_status` (`review_status`),
  ADD KEY `idx_news_id` (`news_id`) COMMENT '按溯源新闻去重（同一新闻只抽取一次）';
