-- ============================================================
-- V25 信源批次七：2026-12-07「分析中心卡片补齐·爬虫侧深化」P0 一手源（cp_source 幂等种子）
-- 依据：分析中心卡片补齐与AI分析预测实施方案.md §8（爬虫侧深化方案）；
--       2026-12-07 逐源 curl 实测勘察结论见对应选择器头部注释
--       （services/ums-crawler-py/selectors/cn_{11,12}_*.yaml）
--      CN-11 中国政府采购网（中标公告）：cggg/zygg/zbgg + cggg/dfgg/zbgg 均 200 SSR
--        （ul.c_list_bid > li，详情 div.vF_detail_content 含 <table>），启用
--      CN-12 国家发改委政策发布：xxgk/zcfb/tz + ghwb 均 200 SSR
--        （ul.u-list > li，详情 meta[ArticleTitle/PubDate] + div.TRS_Editor，附件 PDF 跟采），启用
-- 用途：为「市场规模与趋势」主口径（签约/中标容量）与政策预测基准补一手事实源，
--       由 Java 侧 AI 抽取管道按关键词过滤噪声并结构化为 cp_competitor_event。
-- 幂等：INSERT ... ON DUPLICATE KEY UPDATE，重复执行不产生副作用
-- ============================================================

INSERT INTO `cp_source`
  (`source_id`, `source_name`, `region`, `source_type`, `entry_url`, `crawl_enabled`, `crawl_frequency`, `priority`, `language`, `category`, `crawl_status`, `remark`) VALUES
  ('CN-11', '中国政府采购网（中标公告）', '中国', '政府机构/招投标公告',
   'http://www.ccgp.gov.cn/cggg/zygg/zbgg/', 1, '1/day', 'P0', 'zh-CN',
   '["BESS", "Market", "Procurement"]', 'NotRun',
   '联调通过（2026-12-07）：中央/地方中标公告列表 ul.c_list_bid > li 纯 SSR 可解析，发布时间/地域/采购人在 <em>；详情 div.vF_detail_content 含 <table>（table_selectors 结构化标的信息与公告概要）、标题 div.vF_detail_header h2、发布时间 #pubTime；站点检索接口有频控故走栏目列表。通用采购站含医疗/建设噪音，储能相关性由 Java 侧 AI 抽取按关键词过滤。仅采公开页面不绕频控；黄金样本 CN-11_list/detail.html 回归通过'),
  ('CN-12', '国家发展改革委政策发布', '中国', '政府机构/政策发布',
   'https://www.ndrc.gov.cn/xxgk/zcfb/tz/', 1, '1/day', 'P0', 'zh-CN',
   '["BESS", "Policy", "Power Market"]', 'NotRun',
   '联调通过（2026-12-07）：通知/规划文本列表 ul.u-list > li 纯 SSR（须用 > 限定，规避 popbox 嵌套 li），日期为收尾 <span>；详情 meta[name=ArticleTitle]/meta[name=PubDate] + div.TRS_Editor 正文，正文底部 div.attachment 的 PDF 附件由 follow_attachments 跟采（.ofd 版式文件不解析）。能源/电力政策原文直接支撑市场规模与趋势主口径与政策预测基准；黄金样本 CN-12_list/detail.html 回归通过')
ON DUPLICATE KEY UPDATE
  `source_name` = VALUES(`source_name`),
  `region` = VALUES(`region`),
  `source_type` = VALUES(`source_type`),
  `entry_url` = VALUES(`entry_url`),
  `crawl_enabled` = VALUES(`crawl_enabled`),
  `crawl_frequency` = VALUES(`crawl_frequency`),
  `priority` = VALUES(`priority`),
  `language` = VALUES(`language`),
  `category` = VALUES(`category`),
  `remark` = VALUES(`remark`);
