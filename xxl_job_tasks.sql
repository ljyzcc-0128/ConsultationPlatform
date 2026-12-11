-- MySQL dump 10.13  Distrib 26.7.0, for macos26.6 (arm64)
--
-- Host: localhost    Database: xxl_job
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
-- 生产环境导入脚本：定时任务 + 执行器分组（基础数据来自本地 2026-11-16，2026-11-24 补 AI 分析类任务）
-- 注意：全部任务为停止状态，导入后在调度中心「任务管理」里逐个 START
-- 导入命令（仅首次/全新环境；已有数据的环境请勿整文件重跑，会主键冲突）：
--   docker exec -i ums-mysql mysql -uroot -p"$MYSQL_ROOT_PASSWORD" xxl_job < xxl_job_tasks.sql
-- 已部署环境补 AI 任务（77 等），用单独 INSERT：见文件末尾「增量补 AI 任务」段
-- Dumping data for table `xxl_job_info`
--

LOCK TABLES `xxl_job_info` WRITE;
/*!40000 ALTER TABLE `xxl_job_info` DISABLE KEYS */;
INSERT INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (4,1,'晶彩供应链日报卡片推送（工作日 09:00）','2026-10-29 15:46:08','2026-10-29 15:46:08','ums','','CRON','0 0 9 ? * MON-FRI','DO_NOTHING','FIRST','jingcaiDigestJob','','SERIAL_EXECUTION',0,0,'BEAN','','GLUE代码初始化','2026-10-29 15:46:08','',0,0,0);
INSERT INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (5,1,'供应链-广期所仓单采集（每日07:00/18:00）','2026-11-09 16:21:08','2026-11-09 16:21:08','jinxiansen','','CRON','0 0 7,18 * * ?','DO_NOTHING','FIRST','supplyChainGfexJob','','SERIAL_EXECUTION',0,1,'BEAN',NULL,NULL,'2026-11-09 16:21:08','',0,0,0);
INSERT INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (6,1,'卓创资讯氮气采集（华东早间提示，每日08:45）','2026-11-10 09:42:52','2026-11-10 14:01:47','ums','','CRON','0 45 8 * * ?','DO_NOTHING','FIRST','supplyChainSci99Job','','SERIAL_EXECUTION',120,1,'BEAN',NULL,'GLUE代码初始化','2026-11-10 09:42:52',NULL,0,0,0);
INSERT INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (7,1,'供应链SMM日报价采集-日度指标(工作日12:00/17:00)','2026-11-10 11:08:02','2026-11-10 14:01:51','ums','','CRON','0 0 12,17 ? * MON-FRI','DO_NOTHING','FIRST','supplyChainSmmJob','daily','SERIAL_EXECUTION',300,1,'BEAN',NULL,NULL,'2026-11-10 11:08:02','',0,0,0);
INSERT INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (8,1,'供应链SMM周报价采集-周度指标(周一/周四/周五18:00)','2026-11-10 11:17:14','2026-11-10 14:01:56','ums','','CRON','0 0 18 ? * MON,THU,FRI','DO_NOTHING','FIRST','supplyChainSmmJob','weekly','SERIAL_EXECUTION',300,1,'BEAN',NULL,NULL,'2026-11-10 11:17:14','',0,0,0);
INSERT INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (9,1,'供应链SMM月报价采集-月度指标(每月10日)','2026-11-10 11:17:14','2026-11-10 14:02:02','ums','','CRON','0 0 10 10 * ?','DO_NOTHING','FIRST','supplyChainSmmJob','monthly','SERIAL_EXECUTION',300,1,'BEAN',NULL,NULL,'2026-11-10 11:17:14','',0,0,0);
INSERT INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (10,1,'资讯信源定时采集（每日早上6点扫描到期信源）','2026-11-10 15:10:28','2026-11-10 15:46:00','ums','','CRON','0 0 6 * * ?','DO_NOTHING','FIRST','crawlScheduledJob','20','SERIAL_EXECUTION',3600,0,'BEAN',NULL,NULL,'2026-11-10 15:10:28','',0,0,0);
INSERT INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (11,1,'分析中心-维度每日AI综述（主路径为AI分析落库事件驱动、30s防抖合并；本条10:30/15:30为兜底补跑）','2026-11-24 00:00:00','2026-11-24 00:00:00','ums','','CRON','0 30 10,15 * * ?','DO_NOTHING','FIRST','dimensionBriefJob','','SERIAL_EXECUTION',300,1,'BEAN',NULL,NULL,'2026-11-24 00:00:00','',0,0,0);
INSERT INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (12,1,'咨询中心-事件情报每日生成（每日11:30，排在抓取之后）','2026-11-24 00:00:00','2026-11-24 00:00:00','ums','','CRON','0 30 11 * * ?','DO_NOTHING','FIRST','insightGenerationJob','','SERIAL_EXECUTION',1800,0,'BEAN',NULL,NULL,'2026-11-24 00:00:00','',0,0,0);
INSERT INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (13,1,'分析中心-竞对事件/产品每日抽取兜底（每日10:45/15:45，排在采集与AI分析之后；日常亦由入库事件驱动，本条为兜底）','2026-12-02 00:00:00','2026-12-02 00:00:00','ums','','CRON','0 45 10,15 * * ?','DO_NOTHING','FIRST','competitorEventExtractJob','','SERIAL_EXECUTION',600,0,'BEAN',NULL,NULL,'2026-12-02 00:00:00','',0,0,0);
INSERT INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES (14,1,'分析中心-市场指标抽取（F层研究/数据集源，每月1日12:00；按news_id幂等，重复调度零token）','2026-12-11 00:00:00','2026-12-11 00:00:00','ums','','CRON','0 0 12 1 * ?','DO_NOTHING','FIRST','marketMetricExtractJob','','SERIAL_EXECUTION',600,0,'BEAN',NULL,NULL,'2026-12-11 00:00:00','',0,0,0);
/*!40000 ALTER TABLE `xxl_job_info` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Dumping data for table `xxl_job_group`
--

LOCK TABLES `xxl_job_group` WRITE;
/*!40000 ALTER TABLE `xxl_job_group` DISABLE KEYS */;
INSERT INTO `xxl_job_group` (`id`, `app_name`, `title`, `address_type`, `address_list`, `update_time`) VALUES (1,'ums-main-executor','UMS主服务执行器',0,NULL,NULL);
/*!40000 ALTER TABLE `xxl_job_group` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-11-16  9:08:23

-- =====================================================================
-- 增量补 AI 任务（已部署环境，如 77，勿重跑上方整段 LOCK 导入）
-- 执行：docker exec -i ums-mysql mysql -uroot -p"$MYSQL_ROOT_PASSWORD" xxl_job < 本文件
-- 或在 Navicat 选中以下语句运行。INSERT IGNORE 保证重复执行不报错。
-- 导入后到调度中心「任务管理」找到这几条 → 点「启动」。
-- =====================================================================
INSERT IGNORE INTO `xxl_job_info` (`id`, `job_group`, `job_desc`, `add_time`, `update_time`, `author`, `alarm_email`, `schedule_type`, `schedule_conf`, `misfire_strategy`, `executor_route_strategy`, `executor_handler`, `executor_param`, `executor_block_strategy`, `executor_timeout`, `executor_fail_retry_count`, `glue_type`, `glue_source`, `glue_remark`, `glue_updatetime`, `child_jobid`, `trigger_status`, `trigger_last_time`, `trigger_next_time`) VALUES
(11,1,'分析中心-维度每日AI综述（主路径为AI分析落库事件驱动、30s防抖合并；本条10:30/15:30为兜底补跑）','2026-11-24 00:00:00','2026-11-24 00:00:00','ums','','CRON','0 30 10,15 * * ?','DO_NOTHING','FIRST','dimensionBriefJob','','SERIAL_EXECUTION',300,1,'BEAN',NULL,NULL,'2026-11-24 00:00:00','',0,0,0),
(12,1,'咨询中心-事件情报每日生成（每日11:30，排在抓取之后）','2026-11-24 00:00:00','2026-11-24 00:00:00','ums','','CRON','0 30 11 * * ?','DO_NOTHING','FIRST','insightGenerationJob','','SERIAL_EXECUTION',1800,0,'BEAN',NULL,NULL,'2026-11-24 00:00:00','',0,0,0),
(13,1,'分析中心-竞对事件/产品每日抽取兜底（每日10:45/15:45，排在采集与AI分析之后；日常亦由入库事件驱动，本条为兜底）','2026-12-02 00:00:00','2026-12-02 00:00:00','ums','','CRON','0 45 10,15 * * ?','DO_NOTHING','FIRST','competitorEventExtractJob','','SERIAL_EXECUTION',600,0,'BEAN',NULL,NULL,'2026-12-02 00:00:00','',0,0,0),
(14,1,'分析中心-市场指标抽取（F层研究/数据集源，每月1日12:00；按news_id幂等，重复调度零token）','2026-12-11 00:00:00','2026-12-11 00:00:00','ums','','CRON','0 0 12 1 * ?','DO_NOTHING','FIRST','marketMetricExtractJob','','SERIAL_EXECUTION',600,0,'BEAN',NULL,NULL,'2026-12-11 00:00:00','',0,0,0);
