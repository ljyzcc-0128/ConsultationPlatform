-- MySQL dump 10.13  Distrib 26.7.0, for macos26.6 (arm64)
--
-- Host: 127.0.0.1    Database: cp_news
-- ------------------------------------------------------
-- Server version	26.7.0

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
-- -------------------------------------------------------------
-- 后台管理模块种子数据（来源：本地开发库 2026-11-24）
-- 范围：cp_source / cp_user / cp_subscription（cp_news 库）+ xxl_job_group / xxl_job_info（xxl_job 库）
-- 幂等：REPLACE INTO，可重复导入不冲突；不含业务数据（新闻/分析/日志）
-- 导入：mysql -uroot -p < 03-admin_seed_data.sql（脚本内自带 USE 切库）
-- -------------------------------------------------------------
USE cp_news;
-- Dumping data for table `cp_source`
--

LOCK TABLES `cp_source` WRITE;
/*!40000 ALTER TABLE `cp_source` DISABLE KEYS */;
REPLACE INTO `cp_source` (`source_id`, `source_name`, `region`, `source_type`, `entry_url`, `crawl_enabled`, `crawl_frequency`, `priority`, `credibility_tier`, `pagination`, `fetch_detail`, `date_filter`, `language`, `category`, `last_crawl_time`, `crawl_status`, `remark`, `created_at`, `updated_at`) VALUES ('CN-01','中国储能网 ESCN','中国','行业媒体/政策聚合','https://www.escn.com.cn/news/564.html',1,'1/day','P0',2,1,1,1,'zh-CN','[\"BESS\", \"Policy\"]','2026-11-23 03:42:16','Success','页面为静态HTML，选择器已联调通过（2026-09-18）','2026-09-18 15:41:21','2026-11-23 13:14:53'),('CN-02','广东省水力和新能源发电工程学会','中国','行业组织/政策聚合','https://www.gdshe.org/list/7.html',1,'1/day','P0',2,1,1,1,'zh-CN','[\"BESS\", \"Policy\"]','2026-11-23 03:45:23','Success','静态HTML，列表+详情选择器已联调通过','2026-09-18 15:41:21','2026-11-23 13:14:53'),('CN-03','国际储能网','中国','行业媒体/政策聚合','https://mchuneng.in-en.com/',1,'1/day','P1',2,1,1,1,'zh-CN','[\"BESS\", \"Policy\"]','2026-11-23 03:48:02','Success','移动端入口；栏目页在 chuneng.in-en.com（policy/ees/ees-cailiao/xiangmu）；标准 UA 超时改用浏览器 UA，站点偶发断连有重试（2026-11-10）','2026-11-10 15:11:40','2026-11-23 13:14:53'),('CN-04','时代储能网','中国','行业媒体','https://eraes.com.cn/sy',1,'1/day','P1',2,1,1,1,'zh-CN','[\"BESS\", \"Policy\"]','2026-11-23 04:48:24','Success','全站 Vue SPA 需 Playwright（js_render）；栏目为动态路由，首页聚合各栏目最新内容单入口抓取；渲染等待约 10s（2026-11-10）','2026-11-10 15:11:40','2026-11-23 13:14:53'),('CN-05','数字储能网','中国','行业媒体','https://www.desn.com.cn/index.html',0,'1/day','P1',2,1,1,1,'zh-CN','[\"BESS\", \"Policy\"]','2026-11-10 07:16:45','Success','确认停用（2026-11-17 复检）：https 仍 503 升级维护占位页，http 302 至 escn.com.cn（CN-01 已覆盖该内容源）；yaml 保留供站点恢复后复检','2026-11-10 15:11:40','2026-11-17 14:59:58'),('CN-06','阳光电源','中国','企业官网/厂商资讯','https://www.sungrowpower.com/en/news-media-news-list',1,'1/day','P2',2,1,1,1,'en','[\"BESS\", \"Power Market\"]','2026-11-23 01:58:23','Success','监测型去重；中文站 /zh 不可达(404)，唯一可用入口为英文站故 language=en；Next.js SPA 需 Playwright（2026-11-10）','2026-11-10 15:11:40','2026-11-23 09:58:22'),('CN-07','海博思创','中国','企业官网/厂商资讯','https://www.hyperstrong.com/news/company-news',1,'1/day','P2',2,1,1,1,'zh-CN','[\"BESS\", \"Power Market\"]','2026-11-23 04:03:11','Success','监测型去重；三栏目 company-news/exhibition-events/industry-insights；列表与详情均 JS 渲染 js_render（2026-11-10）','2026-11-10 15:11:40','2026-11-23 13:14:53'),('CN-08','CATL','中国','企业官网/厂商资讯','https://www.catl.com/news/',1,'1/day','P2',2,1,1,1,'zh-CN','[\"BESS\", \"Power Market\"]','2026-11-23 01:58:49','Success','监测型去重；静态列表 /news/NNNNN.html；robots.txt 为 200 空 404 页按允许处理（2026-11-10）','2026-11-10 15:11:40','2026-11-23 09:58:48'),('CN-09','CNAS','中国','认证机构/标准动态','https://www.cnas.org.cn/',1,'1/day','P2',2,1,1,1,'zh-CN','[\"Policy\", \"BESS\"]','2026-11-23 04:04:11','Success','监测型去重；通知公告/认可公告栏目列表 JS 装载，采用首页静态聚合块抓取 /zxzx/*/art/ 文章（2026-11-10）','2026-11-10 15:11:40','2026-11-23 13:14:53'),('CN-10','SAMR标准平台','中国','标准平台/官方监测','https://std.samr.gov.cn/gb/gbOpinion',1,'1/day','P2',2,1,1,1,'zh-CN','[\"Policy\", \"BESS\"]','2026-11-23 04:04:40','Success','监测型去重；国家标准列表为纯 JS 应用（gbQueryPage XHR），js_render 渲染表格行；详情 gbDetailed?id 链接（2026-11-10）','2026-11-10 15:11:40','2026-11-23 13:14:53'),('INT-01','Utility Dive','海外/美国为主','能源行业媒体','https://www.utilitydive.com/topic/storage/',1,'1/day','P0',2,1,1,1,'en','[\"BESS\", \"Power Market\"]','2026-11-23 04:05:47','Success','fetch_transport:curl 方案联调通过（2026-11-17）：WAF 按 TLS 指纹拦 httpx/无头浏览器，系统 curl 直连 200；列表 26 条全 /news/，详情 h1.display-heading-04 + div.article-body + JSON-LD datePublished 兜底；黄金样本回归测试通过','2026-09-18 15:41:21','2026-11-23 13:14:53'),('INT-02','Energy-Storage.news','全球','储能行业媒体','https://www.energy-storage.news/category/news/',1,'1/day','P0',2,1,1,1,'en','[\"BESS\", \"Power Market\"]','2026-11-10 07:19:28','Failed','WordPress架构，选择器已联调通过','2026-09-18 15:41:21','2026-11-23 13:14:53'),('INT-03','eszoneo','全球/欧洲为主','储能政策情报','https://eszoneo.com/intel/policy-updates',1,'1/day','P0',2,1,1,1,'en','[\"BESS\", \"Policy\"]','2026-11-23 04:06:09','Success','复测通过（2026-11-18）：渲染 15 条 themes_intel 卡片正常，inline 摘要模式持续有效；页面 DOM 常驻 vcode/register 组件但未拦截未登录访客列表渲染（非采集墙）；此前 2026-11-17 联调结论维持：卡片无公开详情页，全文需账号不绕登录','2026-09-18 15:41:21','2026-11-23 13:14:53'),('INT-04','ESS News','全球','储能行业媒体','https://www.ess-news.com/category/markets/policy/',1,'1/day','P1',2,1,1,1,'en','[\"BESS\", \"Policy\"]','2026-11-23 04:10:33','Success','WordPress/pvmagazine 主题；robots Crawl-delay=10 已按 10s 限流；文章 /YYYY/MM/DD/slug/ 结构已联调（2026-11-10）','2026-11-10 15:11:40','2026-11-23 13:14:53'),('INT-05','FERC','海外/美国为主','监管机构/政策发布','https://www.ferc.gov/news-events/news/news-releases-headlines',0,'1/day','P1',2,1,1,1,'en','[\"Policy\", \"Power Market\"]','2026-11-10 07:52:11','Success','IP 级屏蔽复测（2026-11-17 / 2026-11-18）：全域名含 elibrary/RSS/API 一律 Cloudflare 403 Attention Required，curl 与 Playwright 同拒，非对抗原则下本网络无可用通道；启用条件：海外出口或白名单，恢复后按 Drupal 预置选择器联调','2026-11-10 15:11:40','2026-11-18 09:23:25'),('INT-06','ESG Today','全球','ESG/储能行业媒体','https://www.esgtoday.com/category/esg-news/',1,'1/day','P1',2,1,1,1,'en','[\"BESS\", \"Policy\"]','2026-11-23 04:11:28','Success','WordPress 架构静态可读，含储能/能源转型报道；robots 对 UMSBot 合规（2026-11-10）','2026-11-10 15:11:40','2026-11-23 13:14:53'),('INT-07','DOE','海外/美国为主','政府机构/政策发布','https://www.energy.gov/newsroom',1,'1/day','P1',2,1,1,1,'en','[\"BESS\", \"Policy\"]','2026-11-23 04:11:51','Success','Drupal 架构，文章 /articles/<slug>；正文 div.field--name-body，静态联调通过（2026-11-10）','2026-11-10 15:11:40','2026-11-23 13:14:53'),('INT-08','Energy Trend','全球/亚洲为主','行业媒体/市场研究','https://www.energytrend.com/news/',1,'1/day','P1',2,1,1,1,'en','[\"BESS\", \"Power Market\"]','2026-11-23 04:13:20','Success','TrendForce 旗下；多栏目 /news/ + /research/；robots 禁 /page/ 分页故单页抓取（2026-11-10）','2026-11-10 15:11:40','2026-11-23 13:14:53'),('INT-09','欧盟法规监测','海外/欧洲为主','政策聚合/官方监测','https://european-union.europa.eu/news-and-events_en',1,'1/day','P2',2,1,1,1,'en','[\"Policy\", \"BESS\"]','2026-11-23 04:16:47','Success','监测型去重；条目跨域（ec.europa.eu/commission.europa.eu）已 normalize；presscorner 详情为 Angular SPA 需 Playwright（2026-11-10）','2026-11-10 15:11:40','2026-11-23 13:14:53'),('INT-10','Ember','全球','能源转型数据/研究机构','https://ember-energy.org/latest-insights/',1,'1/day','P2',2,1,1,1,'en','[\"BESS\", \"Power Market\"]',NULL,'Failed','监测型去重；Cloudflare 挑战拦截 httpx，js_render 渲染；洞察/数据集发布列表（2026-11-12）','2026-11-13 09:13:21','2026-11-23 13:14:53'),('INT-11','IRENA','全球','国际组织/数据出版物','https://www.irena.org/Data',1,'1/day','P2',2,1,1,1,'en','[\"BESS\", \"Power Market\"]','2026-11-23 04:30:36','Success','监测型去重；Azure WAF + SPA 拦截 httpx，js_render 渲染；能源转型展望/统计数据页（2026-11-12）','2026-11-13 09:13:21','2026-11-23 13:14:53'),('INT-12','IEA','全球','国际组织/数据出版物','https://www.iea.org/news',1,'1/day','P2',2,1,1,1,'en','[\"BESS\", \"Power Market\"]',NULL,'Failed','监测型去重；article 列表 SSR 可读，news 单入口（/reports 为按钮云无日期不兼容未混抓）；分页 ?page=N；UA UMSBot 可用（2026-11-12）','2026-11-13 09:13:21','2026-11-23 13:14:53'),('INT-13','SolarPower Europe','全球/欧洲为主','行业协会/报告出版物','https://www.solarpowereurope.org/news',1,'1/day','P2',2,1,1,1,'en','[\"BESS\", \"Power Market\"]','2026-11-23 05:05:25','Success','监测型去重；Nuxt SPA，/insights* 均 404 唯一可用入口为 /news；js_render 9s，div.publication 列表，分页参数站点忽略仅单页；press-release 详情部分无日期元素（2026-11-12）','2026-11-13 09:13:21','2026-11-23 13:14:53'),('INT-14','Nord Pool','海外/欧洲为主','电力交易所/市场数据','https://www.nordpoolgroup.com/en/',1,'1/day','P2',2,1,1,1,'en','[\"Power Market\", \"BESS\"]','2026-11-23 04:35:48','Success','监测型去重；Episerver+Alpine.js，新闻列表 XHR 注入，js_render 12s 抓首页 Latest news 区块（li.message）；白皮书非列表页；站点有新闻稿 RSS 可后续切 XML（2026-11-12）','2026-11-13 09:13:21','2026-11-23 13:14:53'),('INT-15','AEMO','海外/澳大利亚','电力市场运营/报告出版物','https://web.archive.org/web/20991231/https://www.aemo.com.au/library/major-publications',0,'1/day','P2',2,1,1,1,'en','[\"Power Market\", \"BESS\"]',NULL,'NotRun','yaml 已产出（2026-11-17）：aemo.com.au 全域名 IP 级 403，参考 INT-10 走 Wayback 存档方案；2026-11-18 复测 web.archive.org（http/https + archive.org API）均 TCP 超时被墙，无法联调，选择器维持预置占位；海外出口可用后冒烟修订再启用','2026-11-13 09:13:21','2026-11-18 09:23:25'),('INT-16','ACERA','海外/智利','行业协会/报告出版物','https://www.acera.cl/noticias/',1,'1/day','P2',2,1,1,1,'es','[\"Power Market\", \"BESS\"]','2026-11-23 04:36:40','Success','监测型去重；智利新能源协会，WordPress SSR /noticias/（/centro-de-informacion 为导航聚合页）；西语列表日期 dateparser 不识别，详情页 ISO time 兜底（2026-11-12）','2026-11-13 09:13:21','2026-11-23 13:14:53'),('INT-17','Energy Storage Europe','海外/欧洲为主','行业协会/报告出版物','https://energystorageeurope.eu/publications/activity-reports/',1,'1/day','P2',2,1,1,1,'en','[\"BESS\", \"Policy\"]','2026-11-23 04:38:19','Success','监测型去重；静态站，activity-reports/policy-papers/reports-and-studies/current-news 多栏目（2026-11-12）','2026-11-13 09:13:21','2026-11-23 13:14:53'),('INT-18','Baringa','全球','咨询机构/洞察出版物','https://www.baringa.com/en/insights/',1,'1/day','P2',2,1,1,1,'en','[\"BESS\", \"Power Market\"]','2026-11-23 04:40:56','Success','监测型去重；Vue SPA 列表客户端渲染 js_render 9s（div.listing__results>div.card×12/页，无 URL 分页）；日期 meta article:published_time；正文 div.rich-text__inner（2026-11-12）','2026-11-13 09:13:21','2026-11-23 13:14:53'),('INT-19','Renewables Now','全球','行业媒体','https://renewablesnow.com/news/energy-storage/',1,'1/day','P2',2,1,1,1,'en','[\"BESS\", \"Power Market\"]',NULL,'Failed','监测型去重；P#4/M#11 双方信源；2026-11-12 复测 403 已解除；屏 UMSBot 需 Chrome UA；储能板块 24 条/页；页内有响应式双份渲染，页内重复由 Java 端 original_url 去重兜底；详情页订阅墙不绕过（2026-11-12）','2026-11-13 09:13:21','2026-11-23 13:14:53'),('M-07','ESN Premium','全球','储能行业媒体/订阅栏目','https://www.energy-storage.news/premium/',0,'1/day','P1',2,1,1,1,'en','[\"BESS\", \"Power Market\"]',NULL,'NotRun','条件接入（2026-11-17 / 2026-11-18 复测）：/premium/ 均为 Cloudflare Just a moment 挑战 403（免费主站 INT-02 正常）；同站异库不强行绕过；选择器 yaml 已预置（m_07_esn_premium.yaml，复用 INT-02 WordPress 结构）；启用条件：账号订阅+IP 白名单或 Cloudflare 放行','2026-11-17 14:59:58','2026-11-18 09:23:25'),('P-20','SolarPower Europe 报告出版物','海外/欧洲','行业协会/研究报告','https://www.solarpowereurope.org/publications',1,'1/day','P2',2,1,1,1,'en','[\"BESS\", \"Policy\", \"Solar\"]',NULL,'Failed','联调通过（2026-11-18）：/publications 当日恢复可达（11-12 时为 JS 注入无稳定结构）；Nuxt SPA js_render 9s，div.publication 单页 20 条含类型标签；详情三类链接（/advocacy/policy-letters、/advocacy/position-papers、/insights/thematic-reports）均 SSR 公开可达，h1 + c-text-full-width__content + specialTitle__subtitle 日期实测命中；公开 PDF 下载才需表单/会员，详情采集无碍；黄金样本 P-20_list/detail.html 回归测试通过','2026-11-18 09:23:25','2026-11-23 13:14:53'),('TEST-01','测试信源','中国','行业媒体','https://example.com',1,'1/day','P1',2,1,1,1,'zh-CN',NULL,NULL,'Failed','测试创建','2026-09-20 15:01:58','2026-11-10 15:22:33'),('TEST-AUDIT','审计测试信源','未知','行业媒体','https://example.com',1,'1/day','P2',2,1,1,1,'zh-CN',NULL,NULL,'Failed',NULL,'2026-09-20 15:11:32','2026-11-10 15:22:33');
/*!40000 ALTER TABLE `cp_source` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Dumping data for table `cp_user`
--

LOCK TABLES `cp_user` WRITE;
/*!40000 ALTER TABLE `cp_user` DISABLE KEYS */;
REPLACE INTO `cp_user` (`user_id`, `username`, `display_name`, `email`, `roles`, `status`, `provider`, `department`, `department_name`, `external_id`, `created_at`, `updated_at`) VALUES ('00000000-0000-0000-0000-000000000001','admin','系统管理员','admin@jinkoess.com','[\"USER\", \"ADMIN\"]','ACTIVE','LOCAL',NULL,NULL,NULL,'2026-09-20 13:35:51','2026-09-20 13:35:51'),('46ea3d88-b9e6-4d19-9d03-9a8bf138cc0c','carol','Dup','x@x.com','[\"USER\"]','ACTIVE','LOCAL',NULL,NULL,NULL,'2026-09-20 13:43:08','2026-09-20 13:43:08'),('6d999216-f343-4678-9b87-5152cd413c74','test','test','35345@qq.com','[\"USER\"]','ACTIVE','LOCAL',NULL,NULL,NULL,'2026-09-20 16:46:32','2026-09-20 16:46:32');
/*!40000 ALTER TABLE `cp_user` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Dumping data for table `cp_subscription`
--

LOCK TABLES `cp_subscription` WRITE;
/*!40000 ALTER TABLE `cp_subscription` DISABLE KEYS */;
REPLACE INTO `cp_subscription` (`id`, `user_id`, `subscription_type`, `value`, `frequency`, `channel`, `enabled`, `created_at`, `updated_at`) VALUES ('bc8d3ba5-54a6-4ea2-b759-be6399a77100','00000000-0000-0000-0000-000000000001','CONTENT_DOMAIN','Battery Energy Storage','DAILY','IN_APP',1,'2026-11-11 09:30:59','2026-11-11 09:30:59');
/*!40000 ALTER TABLE `cp_subscription` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

USE xxl_job;
-- Dumping data for table `xxl_job_group`
--

LOCK TABLES `xxl_job_group` WRITE;
/*!40000 ALTER TABLE `xxl_job_group` DISABLE KEYS */;
REPLACE INTO `xxl_job_group` (`id`, `app_name`, `title`, `address_type`, `address_list`, `update_time`) VALUES (1,'ums-main-executor','UMS主服务执行器',0,NULL,'2026-11-16 17:30:33');
/*!40000 ALTER TABLE `xxl_job_group` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Dumping data for table `xxl_job_info`
--

LOCK TABLES `xxl_job_info` WRITE;
/*!40000 ALTER TABLE `xxl_job_info` DISABLE KEYS */;
REPLACE INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (4,1,'晶彩供应链日报卡片推送（工作日 09:00）','2026-10-29 15:46:08','2026-10-29 15:46:08','ums','','CRON','0 0 9 ? * MON-FRI','DO_NOTHING','FIRST','jingcaiDigestJob','','SERIAL_EXECUTION',0,0,'BEAN','','GLUE代码初始化','2026-10-29 15:46:08','',0,0,0),(5,1,'供应链-广期所仓单采集（每日07:00/18:00）','2026-11-09 16:21:08','2026-11-09 16:21:08','jinxiansen','','CRON','0 0 7,18 * * ?','DO_NOTHING','FIRST','supplyChainGfexJob','','SERIAL_EXECUTION',0,1,'BEAN',NULL,NULL,'2026-11-09 16:21:08','',0,0,0),(6,1,'卓创资讯氮气采集（华东早间提示→MQ）','2026-11-10 09:42:52','2026-11-10 14:01:47','ums','','CRON','0 30 7 * * ?','DO_NOTHING','FIRST','supplyChainSci99Job','','SERIAL_EXECUTION',120,1,'BEAN',NULL,'GLUE代码初始化','2026-11-10 09:42:52',NULL,0,0,0),(7,1,'供应链SMM日报价采集-日度指标(工作日12:00/17:00)','2026-11-10 11:08:02','2026-11-10 14:01:51','ums','','CRON','0 0 12,17 ? * MON-FRI','DO_NOTHING','FIRST','supplyChainSmmJob','daily','SERIAL_EXECUTION',300,1,'BEAN',NULL,NULL,'2026-11-10 11:08:02','',0,0,0),(8,1,'供应链SMM周报价采集-周度指标(周一/周四/周五18:00)','2026-11-10 11:17:14','2026-11-10 14:01:56','ums','','CRON','0 0 18 ? * MON,THU,FRI','DO_NOTHING','FIRST','supplyChainSmmJob','weekly','SERIAL_EXECUTION',300,1,'BEAN',NULL,NULL,'2026-11-10 11:17:14','',0,0,0),(9,1,'供应链SMM月报价采集-月度指标(每月10日)','2026-11-10 11:17:14','2026-11-10 14:02:02','ums','','CRON','0 0 10 10 * ?','DO_NOTHING','FIRST','supplyChainSmmJob','monthly','SERIAL_EXECUTION',300,1,'BEAN',NULL,NULL,'2026-11-10 11:17:14','',0,0,0),(10,1,'资讯信源定时采集（每30分钟扫描到期信源）','2026-11-10 15:10:28','2026-11-24 08:46:25','ums','','CRON','0 0/30 * * * ?','DO_NOTHING','FIRST','crawlScheduledJob','20','SERIAL_EXECUTION',3600,0,'BEAN',NULL,NULL,'2026-11-10 15:10:28','',1,0,1);
/*!40000 ALTER TABLE `xxl_job_info` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-11-24  9:20:05
