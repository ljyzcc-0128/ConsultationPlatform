-- ============================================================
-- V30 分析中心「每日定时爬取方案 v1.0」调度配置（cp_source 幂等种子）
-- 依据：分析中心_每日定时爬取方案_v1.0.md（§1 分层频率矩阵 / §2 每日定时任务清单）
-- 变更范围（2026-12-08）：仅注册并设定**新增信源** CN-13 / CN-14 / CN-15；
--   存量信源一律保持默认 crawl_frequency='1/day'（不改动 INT-11/13/18、CN-06~10、P-18 等，
--   避免影响既有日抓覆盖——按用户确认）。
-- 机制说明：全局 XXL-JOB crawlScheduledJob 每 10 分钟扫描 crawl_enabled=1 的信源，
--   按 CrawlScheduler.isDue() = (now - last_crawl_time) >= FrequencyParser.parse(crawl_frequency)
--   判定到期；频率仅此一处（cp_source.crawl_frequency），无独立调度文件。
--   FrequencyParser 已支持 N/day|week|month|hour（month=30 天，为后续指标层月任务预留）。
-- 新增信源连接器（本次实现，见 services/ums-crawler-py/connectors/api_source.py）：
--   ApiConnector 扩展支持 POST JSON 列表 + 详情委托 WebPageConnector（HTML 选择器 / PDF pypdf）。
--   - CN-13 GGZY：POST getTradList 取列表，detail_url_replaces 将 /a/ 外壳页改写为 /b/ 正文页。
--   - CN-14 巨潮：POST hisAnnouncement/query 取列表，详情为 static.cninfo.com.cn 的 PDF（pypdf 抽取）。
--   - CN-15 海辰：SSR 产品页，WebPage 连接器可直接解析（周抓，低频变更监测）。
-- 一次性：历史回填 T-H01（Wayback/历史报告页）按 extractRange 手动触发，不排程。
-- 排除：INT-02 / INT-10 / INT-12 / INT-19 / P-20 为待修信源，修复后按 T-E07/T-M01/T-M02 位置并入。
-- 幂等：INSERT ... ON DUPLICATE KEY UPDATE 重复执行无副作用
-- ============================================================

-- 注册三个新增信源（T-C03 CN-13 / T-C04 CN-14 / T-R04 CN-15），均启用
INSERT INTO `cp_source`
  (`source_id`, `source_name`, `region`, `source_type`, `entry_url`, `crawl_enabled`, `crawl_frequency`,
   `priority`, `pagination`, `fetch_detail`, `language`, `category`, `crawl_status`, `remark`) VALUES
  ('CN-13', '全国公共资源交易平台（招投标/采购公告）', '中国', '政府机构/招投标公告',
   'https://www.ggzy.gov.cn/information/pubTradingInfo/getTradList', 1, '1/day',
   'P0', 1, 1, 'zh-CN', '["BESS", "Market", "Procurement"]', 'NotRun',
   '已启用（2026-12-08）：列表走 ApiConnector POST getTradList（x-www-form-urlencoded，FINDTXT=储能，返回 JSON data.records）；详情经 detail_url_replaces 将 /html/a/ 外壳页改写为 /html/b/ SSR 正文页后由 WebPageConnector 解析（h4.h4_o / #mycontent）。选择器 cn_13_ggzy.yaml。注意高频触发验证码 code 829，已设 request_interval_sec=3 低频抓取，失败进次日重试，不绕验证码。用途：签约/中标容量口径（T-C03）。'),
  ('CN-14', '上市公司公告（巨潮资讯·签约/订单/中标）', '中国', '上市公司公告',
   'http://www.cninfo.com.cn/new/hisAnnouncement/query', 1, '1/day',
   'P0', 1, 1, 'zh-CN', '["BESS", "Company", "Procurement"]', 'NotRun',
   '已启用（2026-12-08）：列表走 ApiConnector POST hisAnnouncement/query（column=szse 覆盖沪/深，searchkey=储能，announcementTime 为 epoch 毫秒，announcementTitle 去 <em> 标签）；详情为 static.cninfo.com.cn 的 PDF，由 WebPageConnector 识别 PDF 走 pypdf 抽取正文。选择器 cn_14_cninfo.yaml。用途：企业签约/订单/中标容量口径（T-C04）。'),
  ('CN-15', '海辰储能产品库', '中国', '厂商官网/产品库',
   'https://www.hithium.com/products/cell.html', 1, '1/week',
   'P1', 0, 1, 'zh-CN', '["BESS", "Product"]', 'NotRun',
   '联调通过（2026-12-08）：hithium.com/products/*.html 全静态 SSR，无 WAF；5 品类页各含规格表 div.product-list.pc（div 表格，非 <table>），以「品类页=详情、规格表=正文」建模，正文供 Java 侧 AI 抽取为 cp_product_spec（T-R04）。BYD/远景为 JS SPA、EVE 无详情链接，暂未纳入纯选择器方案。属低频变更监测型，周抓。')
ON DUPLICATE KEY UPDATE
  `source_name` = VALUES(`source_name`),
  `region` = VALUES(`region`),
  `source_type` = VALUES(`source_type`),
  `entry_url` = VALUES(`entry_url`),
  `crawl_enabled` = VALUES(`crawl_enabled`),
  `crawl_frequency` = VALUES(`crawl_frequency`),
  `priority` = VALUES(`priority`),
  `pagination` = VALUES(`pagination`),
  `fetch_detail` = VALUES(`fetch_detail`),
  `language` = VALUES(`language`),
  `category` = VALUES(`category`),
  `remark` = VALUES(`remark`);
