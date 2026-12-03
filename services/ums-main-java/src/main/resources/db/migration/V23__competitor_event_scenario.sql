-- V23: 竞对事件新增「应用场景」列（分析中心·市场规模与趋势维度 市场结构口径）
-- 由 AI 抽取管道写入（cp_competitor_event.scenario），枚举：
-- 独立储能/光伏配储/风电配储/微电网/备电/AIDC/其他；LLM 无法判断时为 NULL。
-- 历史事件不回填：抽取管道按 news_id 幂等去重，需 force 重抽才会补写该列。
-- 幂等说明：本迁移仅在首次执行时新增列，重复执行由 Flyway 版本记录拦截。

ALTER TABLE `cp_competitor_event`
  ADD COLUMN `scenario` VARCHAR(32) NULL
    COMMENT '应用场景（独立储能/光伏配储/风电配储/微电网/备电/AIDC/其他；AI 抽取）' AFTER `segment`;
