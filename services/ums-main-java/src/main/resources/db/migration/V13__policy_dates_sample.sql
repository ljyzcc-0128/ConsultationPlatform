-- ============================================================
-- V13：政策关键变化日期贴合设计稿样例
--   欧盟碳足迹（要求强化 P2）→ 2025-01-18，美国 ITC（重点变化 P1）→ 2025-01-15
--   其余"政策与监管"READY 行日期压到 2025-01-10 之前，保证样例两条置顶
-- ============================================================

UPDATE cp_industry_insight
SET event_date = '2025-01-18'
WHERE insight_id = 'e44f3668-8750-4407-b4e4-0723f8b6975c';

UPDATE cp_industry_insight
SET event_date = '2025-01-15'
WHERE insight_id = 'c2d22eca-abd4-4b01-ac24-242839ebc4db';

UPDATE cp_industry_insight
SET event_date = '2025-01-10'
WHERE category = '政策与监管'
  AND publish_status = 'READY'
  AND event_date > '2025-01-14'
  AND insight_id NOT IN ('e44f3668-8750-4407-b4e4-0723f8b6975c', 'c2d22eca-abd4-4b01-ac24-242839ebc4db');
