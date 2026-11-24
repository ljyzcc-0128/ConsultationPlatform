-- ============================================================
-- V6：四维度每日综述逐事件核心分析（v2.0 文档 5.2 增强）
-- 综述生成时 LLM 基于每条事件的深度分析字段（keyDetails/关键
-- 数字/BESS 影响）逐事件提炼核心内容，结构化存储；前端在总述
-- 下方渲染「事件核心分析」列表。
-- ============================================================
ALTER TABLE `cp_insight_dimension_brief`
  ADD COLUMN `event_analyses` JSON NULL
    COMMENT '逐事件核心分析：[{insightId,title,importance,coreContent}]'
    AFTER `source_insights`;
