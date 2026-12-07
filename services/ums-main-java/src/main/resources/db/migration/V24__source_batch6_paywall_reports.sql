-- ============================================================
-- V24 信源批次六：2026-12-07「未完成信源清单」P#07/09/10/15/16/18 处置（cp_source 幂等种子）
-- 依据：2026-12-07 公开可访问性勘察（逐源 curl 实测，详见
--       services/ums-crawler-py/selectors/p_{07,09,10,15,16,18}_*.yaml 头部注释）
--      P-18（PV Tech Market Research）：/reports 公开 SSR 静态列表，12 张报告卡片可解析
--        → 写实选择器并启用（crawl_enabled=1）
--      P-07 BNEF：付费墙 + /insights 无日期营销落地页 → 占位 yaml，停用
--      P-09 S&P Global：Akamai Bot Manager 403 → 占位 yaml，停用
--      P-10 Wood Mac：列表 js-layout/AJAX 注入 + 登录墙 → 占位 yaml，停用
--      P-15 InfoLink：销售目录（链接全落 /contact/、无日期/详情）→ 占位 yaml，停用
--      P-16 Rystad：Next.js SPA 列表（SSR 无条目）→ 占位 yaml，停用
-- 幂等：INSERT ... ON DUPLICATE KEY UPDATE，重复执行不产生副作用
-- ============================================================

INSERT INTO `cp_source`
  (`source_id`, `source_name`, `region`, `source_type`, `entry_url`, `crawl_enabled`, `crawl_frequency`, `priority`, `language`, `category`, `crawl_status`, `remark`) VALUES
  ('P-18', 'PV Tech Market Research', '海外/英国为主', '行业媒体/研究报告',
   'https://marketresearch.solarmedia.co.uk/reports/', 1, '1/day', 'P2', 'en', '["BESS", "Power Market", "Solar"]', 'NotRun',
   '联调通过（2026-12-07）：/reports（marketresearch.solarmedia.co.uk 与 research.pv-tech.org 同内容）纯 SSR 静态 HTML，无 WAF/无 SPA 空壳，httpx+parsel 直解；列表 12 张报告卡片（整卡锚点 a[class*=ColumnVariant1_wrapper__]，标题 h3[class*=ColumnVariant1_title__]，类名带 CSS-module 哈希故用前缀匹配抗变）；详情页 h1 + div[class*=informa-text-content-module] 正文实测命中；列表无日期（详情仅 payload contentPublishedDate），报告实体付费但落地页公开，只采公开部分不绕付费；黄金样本 P-18_list/detail.html 回归测试通过'),
  ('P-07', 'BloombergNEF', '全球', '研究机构/研究报告',
   'https://about.bnef.com/insights/clean-energy/new-energy-outlook/', 0, '1/day', 'P2', 'en', '["BESS", "Power Market"]', 'NotRun',
   '占位禁用（2026-12-07 勘察）：入口与 /insights/ 均 200 SSR，但 /insights/ 仅营销落地页，精选报告卡片无发布日期、无新闻流，正文需订阅（register/subscribe 墙）；公开部分无采集价值；yaml 已预置卡片选择器，站点改版为带日期的新闻流后按预置结构修订启用'),
  ('P-09', 'S&P Global', '全球', '研究机构/研究报告',
   'https://www.spglobal.com/en/research-insights/market-insights/energy-commodities', 0, '1/day', 'P2', 'en', '["BESS", "Power Market"]', 'NotRun',
   '占位禁用（2026-12-07 勘察）：入口 403（server: AkamaiGHost，~2KB 错误页），Akamai Bot Manager 拦截（非 Cloudflare），curl/Playwright 亦大概率被拒，非对抗原则下本网络无通道；yaml 已预置选择器；启用条件：海外出口/白名单或 Akamai 放行后冒烟联调'),
  ('P-10', 'Wood Mackenzie', '全球', '研究机构/研究报告',
   'https://www.woodmac.com/market-insights/', 0, '1/day', 'P2', 'en', '["BESS", "Power Market"]', 'NotRun',
   '占位禁用（2026-12-07 勘察）：/market-insights/ 与 news-listing-page 均 200 SSR 外壳，但卡片容器 div.news-grid__cards-wrapper.js-layout-inner 为空，条目靠 js-layout/AJAX 注入（首页残留 mustache 模板），且全文需 Sign in；客户端渲染 + 登录墙，实采需 Playwright + 抓 AJAX 端点（公开端点未确认），暂占位禁用'),
  ('P-15', 'InfoLink', '海外/亚太为主', '研究机构/市场报告',
   'https://www.infolink-group.com/market-report/', 0, '1/day', 'P2', 'en', '["BESS", "Solar", "Power Market"]', 'NotRun',
   '占位禁用（2026-12-07 勘察）：/market-report/solar 与 /energy-storage 均 200 SSR，列出 8/4 条产品报告，但每条链接均指向 /contact/ 销售咨询页，无详情 URL、无发布日期；销售/订阅制产品目录而非新闻列表，公开部分无采集价值；yaml 已预置目录选择器，开设公开资讯列表后修订启用'),
  ('P-16', 'Rystad Energy', '全球', '研究机构/研究报告',
   'https://www.rystadenergy.com/insights?s=', 0, '1/day', 'P2', 'en', '["BESS", "Power Market"]', 'NotRun',
   '占位禁用（2026-12-07 勘察）：/insights?s= 返回 200 Next.js（__NEXT_DATA__），SSR 仅 1 个静态锚点，洞察列表为水合后经 API 异步拉取（Load more 的 link 为 #）；JS SPA 列表，实采需 Playwright 或逆向其 GraphQL/REST 端点（SSR 未暴露），暂占位禁用')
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
