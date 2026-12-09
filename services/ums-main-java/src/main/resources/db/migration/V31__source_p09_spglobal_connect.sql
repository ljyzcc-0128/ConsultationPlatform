-- ============================================================
-- V31 P-09（S&P Global Connect）会员内容源启用（cp_source 幂等种子）
-- 依据：2026-12-08 联调（有头浏览器过 Akamai → 会员登录 → Connect 内部 API 直调）
-- 变更范围：仅注册并启用 **P-09**（crawl_enabled=1）；不改动其它存量信源频率。
-- 连接器：connectors/spg_connect.py（registry 按 connector=spg_connect 分发），
--   运行期免浏览器：读 Playwright storage_state（env UMS_SPG_STATE 指定，默认 /tmp/spg_state.json，
--   不入仓库）携带会话 cookie 调 Connect 只读接口：
--   - 列表 POST proxy.connect.spglobal.com/search/v2/documents（stream + offset 分页，order=ByDate）；
--   - 详情 GET proxy.connect.spglobal.com/masterviewer-api/v1/Document?source=&sourceId=；
--   - 详情内 PDF 附件经 connect→file CDN 302 跳转下载，pypdf 抽正文并入 body。
-- 抓取流：BattStorageReports（报告/洞察）+ BattStorageMarketData（市场数据/预测）
--   + BattStorageProfiles（地理概况）+ BattStorageCompany（公司概况）。
-- 会话刷新（本机手动）：会话过期时重跑登录脚本生成新的 storage_state，覆盖 UMS_SPG_STATE 指向文件。
-- 幂等：INSERT ... ON DUPLICATE KEY UPDATE 重复执行无副作用
-- ============================================================

INSERT INTO `cp_source`
  (`source_id`, `source_name`, `region`, `source_type`, `entry_url`, `crawl_enabled`, `crawl_frequency`,
   `priority`, `pagination`, `fetch_detail`, `language`, `category`, `crawl_status`, `remark`) VALUES
  ('P-09', 'S&P Global', '全球', '研究机构/研究报告',
   'https://connect.spglobal.com/gpe/clean-energy-tech/dashboard/cetbatteriesstorage', 1, '1/day',
   'P2', 1, 1, 'en', '["BESS", "Power Market"]', 'NotRun',
   '已启用（2026-12-08）：Akamai Bot Manager 仅拦公开站；connect.spglobal.com 会员门户经合法会员账号本机有头浏览器登录（Okta，仅需密码）后可过，登录后 Connect 只读 API 用会话 cookie 直调（免浏览器）。连接器 connectors/spg_connect.py（connector=spg_connect），选择器 selectors/p_09_spglobal.yaml：POST /search/v2/documents 取文档流（BattStorageReports/MarketData/Profiles/Company），GET /masterviewer-api/v1/Document 取正文/作者，详情 PDF 附件经 CDN 下载抽正文。会话文件由 UMS_SPG_STATE 指定（默认 /tmp/spg_state.json，不入仓库），过期本机手动重跑登录脚本刷新。非对抗：仅用会员授权访问，不绕验证码/挑战。')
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
