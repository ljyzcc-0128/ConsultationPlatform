-- V22: AI 分析结构升级（资讯详情页三段式：政策要点 / 行业影响 / 企业建议）
-- cp_news_analysis 新增 policy_points / industry_impact / company_suggestions 三列（AI v3 文本输出）。
-- 旧列（core_views / impact / opportunity）保留不删，历史数据不迁移；
-- 前端对旧数据做回退映射：core_views→政策要点、impact→行业影响、opportunity→企业建议。
-- 幂等说明：本迁移仅在首次执行时新增列，重复执行由 Flyway 版本记录拦截。

ALTER TABLE `cp_news_analysis`
  ADD COLUMN `policy_points`       TEXT NULL COMMENT '政策要点（AI v3）' AFTER `opportunity`,
  ADD COLUMN `industry_impact`     TEXT NULL COMMENT '行业影响（AI v3）' AFTER `policy_points`,
  ADD COLUMN `company_suggestions` TEXT NULL COMMENT '企业建议（AI v3）' AFTER `industry_impact`;
