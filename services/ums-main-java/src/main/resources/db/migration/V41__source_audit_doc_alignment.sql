-- ============================================================
-- V41 信源审计对齐《资讯来源汇总v0.1》（2026-12-24 全量巡查）
-- 依据：产品部/市场部抓取数据标准中「重点关注的内容 / 下钻地址 / 窗口」三要素，
--   与 services/ums-crawler-py/selectors/*.yaml 全量比对后的 A 类不一致统一整改。
-- yaml 侧同步改动（entry_urls 多栏目/关键词过滤不在 DB 落地，仅同步主入口）：
--   CN-01 入口拆双（564 + 829-1）、CN-04 七栏目、INT-06/INT-08/CN-09 include_keywords、
--   INT-11 入口 /Data+Publications、INT-17 收敛 activity-reports；
--   CN-05 站点升级维护中待复测、INT-10 保留 archive 代理入口（B 类记录）。
-- 幂等：带 WHERE 的等值 UPDATE，重复执行无副作用
-- ============================================================

UPDATE `cp_source` SET `entry_url` = 'https://eraes.com.cn/chu-neng-zheng-ce.html'
  WHERE `source_id` = 'CN-04' AND `entry_url` <> 'https://eraes.com.cn/chu-neng-zheng-ce.html';

UPDATE `cp_source` SET `entry_url` = 'https://www.iea.org/data-and-statistics/data-tools/monthly-electricity-statistics'
  WHERE `source_id` = 'INT-12' AND `entry_url` <> 'https://www.iea.org/data-and-statistics/data-tools/monthly-electricity-statistics';

UPDATE `cp_source` SET `entry_url` = 'https://www.acera.cl/centro-de-informacion/'
  WHERE `source_id` = 'INT-16' AND `entry_url` <> 'https://www.acera.cl/centro-de-informacion/';

UPDATE `cp_source` SET `entry_url` = 'https://www.solarpowereurope.org/publications?filter=outlook'
  WHERE `source_id` = 'P-20' AND `entry_url` <> 'https://www.solarpowereurope.org/publications?filter=outlook';

UPDATE `cp_source` SET `entry_url` = 'https://www.energy-storage.news/premium/content/?jsf=jet-engine&tax=subjects%3A435'
  WHERE `source_id` = 'M-07' AND `entry_url` <> 'https://www.energy-storage.news/premium/content/?jsf=jet-engine&tax=subjects%3A435';
