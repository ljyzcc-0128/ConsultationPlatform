-- V8：爬虫任务日志表（放弃 MQ 改 HTTP 直推后的采集可观测性落地，替代原死信队列管理）
-- 口径：一次采集触发一行（资讯 + 供应链三类来源共用），errors 记录失败信源/品种/指标及原因
CREATE TABLE `cp_crawler_log` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '自增主键',
    `task_id`      VARCHAR(64)  NOT NULL COMMENT '采集任务 ID（爬虫生成）',
    `source_code`  VARCHAR(64)  NOT NULL COMMENT '信源编码（supplychain/gfex 等）',
    `source_name`  VARCHAR(128) NULL     COMMENT '信源中文名',
    `trigger_type` VARCHAR(20)  NULL     COMMENT '触发方式 SCHEDULED/MANUAL',
    `status`       VARCHAR(20)  NOT NULL COMMENT 'SUCCESS/PARTIAL/FAILED',
    `fetched`      INT          NOT NULL DEFAULT 0 COMMENT '抓取条数',
    `published`    INT          NOT NULL DEFAULT 0 COMMENT '入库条数',
    `failed`       INT          NOT NULL DEFAULT 0 COMMENT '失败条数',
    `errors`       TEXT         NULL     COMMENT '失败明细 JSON 数组（[{stage, error}]）',
    `started_at`   DATETIME     NULL     COMMENT '采集开始时间（UTC）',
    `finished_at`  DATETIME     NULL     COMMENT '采集结束时间（UTC）',
    `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '落库时间',
    PRIMARY KEY (`id`),
    KEY `idx_crawler_log_source` (`source_code`),
    KEY `idx_crawler_log_status` (`status`),
    KEY `idx_crawler_log_created` (`created_at`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = '爬虫任务日志（采集失败原因可观测）';
