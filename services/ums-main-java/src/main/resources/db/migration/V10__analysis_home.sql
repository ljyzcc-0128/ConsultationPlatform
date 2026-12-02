-- ============================================================
-- V10：分析中心·首页（全球储能产业态势总览）数据层
-- 内容：
--   1. cp_indicator_point 扩展预测维度（value_type=ACTUAL/FORECAST + org 机构）
--   2. 新表 cp_forecast_accuracy 机构预测表现（观点/验证结果/机构准确率）
--   3. 新表 cp_project 重点储能项目机会（KPI"项目机会数"= 表内 count）
--   4. 种子数据（is_demo=1）：
--      - lic-lc 电池级碳酸锂：近一年周度实际价格 + 3 机构月度预测（Demo）
--      - 3 条增长信号序列（中东非装机增速/AIDC 配储增速/6.25MWh 大单占比增速，Demo）
--   真实数据（政策计数/竞对事件计数/AI 每日综述/政策关键变化/核心竞对异动）
--   复用既有表，不在本迁移内。
-- ============================================================

-- 1. 指标数据点：值类型（实际/预测）与预测机构维度
--    现存采集链路不写这两列，默认值（ACTUAL / 空串）行为不变；
--    唯一键扩展后，同日同主体可并存多家机构预测行。
ALTER TABLE `cp_indicator_point`
  ADD COLUMN `value_type` VARCHAR(16) NOT NULL DEFAULT 'ACTUAL'
    COMMENT '值类型：ACTUAL 实际值 / FORECAST 预测值' AFTER `subject`,
  ADD COLUMN `org` VARCHAR(64) NOT NULL DEFAULT ''
    COMMENT '预测机构（FORECAST 行填写；ACTUAL 为空串）' AFTER `value_type`,
  DROP KEY `uk_series_date_subject`,
  ADD UNIQUE KEY `uk_series_date_subject_type` (`series_code`, `point_date`, `subject`, `value_type`, `org`);

-- 2. 机构预测表现（首页"机构预测表现"表：机构/最新观点(看涨/看跌)/正错/历史准确率）
CREATE TABLE `cp_forecast_accuracy` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `org_name`      VARCHAR(64)  NOT NULL COMMENT '预测机构名称',
  `stance`        VARCHAR(8)   NOT NULL DEFAULT '看涨' COMMENT '最新观点：看涨/看跌',
  `correct_count` INT          NOT NULL DEFAULT 0 COMMENT '近12个月预测正确次数',
  `wrong_count`   INT          NOT NULL DEFAULT 0 COMMENT '近12个月预测错误次数',
  `accuracy_pct`  DECIMAL(5,2) NULL COMMENT '历史准确率（%）',
  `eval_period`   VARCHAR(32)  NULL COMMENT '评估周期（如 近12个月）',
  `is_demo`       TINYINT      NOT NULL DEFAULT 0 COMMENT '演示数据标记 1=是',
  `source_name`   VARCHAR(128) NULL COMMENT '数据来源名称（溯源）',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_org` (`org_name`),
  KEY `idx_period` (`eval_period`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='机构预测表现';

-- 3. 重点储能项目机会（首页"最新重点机会"表 + KPI 项目机会数）
CREATE TABLE `cp_project` (
  `id`           BIGINT        NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `project_name` VARCHAR(255)  NOT NULL COMMENT '项目名称',
  `country`      VARCHAR(64)   NULL COMMENT '国家/地区',
  `scenario`     VARCHAR(32)   NULL COMMENT '应用场景：电网侧/工商业/数据中心/离网微网等',
  `capacity_mwh` DECIMAL(10,1) NULL COMMENT '规划容量（MWh）',
  `stage`        VARCHAR(16)   NULL COMMENT '阶段：规划中/招标中/已中标/在建/已投运',
  `attention`    INT           NOT NULL DEFAULT 0 COMMENT '关注度（浏览/收藏热度）',
  `event_date`   DATE          NULL COMMENT '最新动态日期',
  `is_demo`      TINYINT       NOT NULL DEFAULT 0 COMMENT '演示数据标记 1=是',
  `source_name`  VARCHAR(128)  NULL COMMENT '数据来源名称（溯源）',
  `created_at`   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_stage` (`stage`),
  KEY `idx_date` (`event_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='重点储能项目机会';

-- ============================================================
-- 种子数据（is_demo=1）
-- ============================================================

-- 2.1 lic-lc 电池级碳酸锂：序列元数据（V1 已插入同主键行，此处按需覆盖，幂等）
INSERT INTO cp_indicator_series
  (`code`, `name`, `unit`, `data_scope`, `source_name`, `latest_value`, `mom_change`, `methodology_note`) VALUES
  ('lic-lc', '电池级碳酸锂', '万元/吨', 'EXTERNAL_MARKET_DATA', 'SMM', 8.6200, 0.50, '电池级碳酸锂现货均价（周度，演示口径）')
  ON DUPLICATE KEY UPDATE
    `name` = VALUES(`name`),
    `unit` = VALUES(`unit`),
    `data_scope` = VALUES(`data_scope`),
    `source_name` = VALUES(`source_name`),
    `latest_value` = VALUES(`latest_value`),
    `mom_change` = VALUES(`mom_change`),
    `methodology_note` = VALUES(`methodology_note`);

-- 2.1.1 lic-lc：近一年周度实际价格（万元/吨，收口 8.62 与序列元数据一致）
INSERT INTO cp_indicator_point (`series_code`, `point_date`, `subject`, `value_type`, `org`, `value`) VALUES
  ('lic-lc', '2025-11-14', '', 'ACTUAL', '', 6.6200),
  ('lic-lc', '2025-11-21', '', 'ACTUAL', '', 6.5800),
  ('lic-lc', '2025-11-28', '', 'ACTUAL', '', 6.5500),
  ('lic-lc', '2025-12-05', '', 'ACTUAL', '', 6.5000),
  ('lic-lc', '2025-12-12', '', 'ACTUAL', '', 6.4700),
  ('lic-lc', '2025-12-19', '', 'ACTUAL', '', 6.4400),
  ('lic-lc', '2025-12-26', '', 'ACTUAL', '', 6.4000),
  ('lic-lc', '2026-01-02', '', 'ACTUAL', '', 6.3800),
  ('lic-lc', '2026-01-09', '', 'ACTUAL', '', 6.3500),
  ('lic-lc', '2026-01-16', '', 'ACTUAL', '', 6.3000),
  ('lic-lc', '2026-01-23', '', 'ACTUAL', '', 6.2800),
  ('lic-lc', '2026-01-30', '', 'ACTUAL', '', 6.2500),
  ('lic-lc', '2026-02-06', '', 'ACTUAL', '', 6.3000),
  ('lic-lc', '2026-02-13', '', 'ACTUAL', '', 6.4200),
  ('lic-lc', '2026-02-20', '', 'ACTUAL', '', 6.5500),
  ('lic-lc', '2026-02-27', '', 'ACTUAL', '', 6.6800),
  ('lic-lc', '2026-03-06', '', 'ACTUAL', '', 6.8000),
  ('lic-lc', '2026-03-13', '', 'ACTUAL', '', 6.9200),
  ('lic-lc', '2026-03-20', '', 'ACTUAL', '', 6.8500),
  ('lic-lc', '2026-03-27', '', 'ACTUAL', '', 6.7800),
  ('lic-lc', '2026-04-03', '', 'ACTUAL', '', 6.8800),
  ('lic-lc', '2026-04-10', '', 'ACTUAL', '', 7.0000),
  ('lic-lc', '2026-04-17', '', 'ACTUAL', '', 7.1200),
  ('lic-lc', '2026-04-24', '', 'ACTUAL', '', 7.0500),
  ('lic-lc', '2026-05-01', '', 'ACTUAL', '', 7.1800),
  ('lic-lc', '2026-05-08', '', 'ACTUAL', '', 7.3000),
  ('lic-lc', '2026-05-15', '', 'ACTUAL', '', 7.2500),
  ('lic-lc', '2026-05-22', '', 'ACTUAL', '', 7.3600),
  ('lic-lc', '2026-05-29', '', 'ACTUAL', '', 7.4800),
  ('lic-lc', '2026-06-05', '', 'ACTUAL', '', 7.5500),
  ('lic-lc', '2026-06-12', '', 'ACTUAL', '', 7.4800),
  ('lic-lc', '2026-06-19', '', 'ACTUAL', '', 7.6000),
  ('lic-lc', '2026-06-26', '', 'ACTUAL', '', 7.7200),
  ('lic-lc', '2026-07-03', '', 'ACTUAL', '', 7.8500),
  ('lic-lc', '2026-07-10', '', 'ACTUAL', '', 7.7800),
  ('lic-lc', '2026-07-17', '', 'ACTUAL', '', 7.9000),
  ('lic-lc', '2026-07-24', '', 'ACTUAL', '', 8.0200),
  ('lic-lc', '2026-07-31', '', 'ACTUAL', '', 8.1500),
  ('lic-lc', '2026-08-07', '', 'ACTUAL', '', 8.0800),
  ('lic-lc', '2026-08-14', '', 'ACTUAL', '', 8.2000),
  ('lic-lc', '2026-08-21', '', 'ACTUAL', '', 8.3200),
  ('lic-lc', '2026-08-28', '', 'ACTUAL', '', 8.2500),
  ('lic-lc', '2026-09-04', '', 'ACTUAL', '', 8.3800),
  ('lic-lc', '2026-09-11', '', 'ACTUAL', '', 8.4500),
  ('lic-lc', '2026-09-18', '', 'ACTUAL', '', 8.3800),
  ('lic-lc', '2026-09-25', '', 'ACTUAL', '', 8.5000),
  ('lic-lc', '2026-10-02', '', 'ACTUAL', '', 8.4200),
  ('lic-lc', '2026-10-09', '', 'ACTUAL', '', 8.5500),
  ('lic-lc', '2026-10-16', '', 'ACTUAL', '', 8.4800),
  ('lic-lc', '2026-10-23', '', 'ACTUAL', '', 8.5800),
  ('lic-lc', '2026-10-30', '', 'ACTUAL', '', 8.5200),
  ('lic-lc', '2026-11-06', '', 'ACTUAL', '', 8.6000),
  ('lic-lc', '2026-11-13', '', 'ACTUAL', '', 8.5600),
  ('lic-lc', '2026-11-20', '', 'ACTUAL', '', 8.6200);

-- 2.2 lic-lc：3 机构月度预测（FORECAST，2026-12 → 2027-06，分歧构成预测区间阴影）
INSERT INTO cp_indicator_point (`series_code`, `point_date`, `subject`, `value_type`, `org`, `value`) VALUES
  ('lic-lc', '2026-12-01', '', 'FORECAST', '中信证券', 8.9000),
  ('lic-lc', '2027-01-01', '', 'FORECAST', '中信证券', 9.1000),
  ('lic-lc', '2027-02-01', '', 'FORECAST', '中信证券', 9.3000),
  ('lic-lc', '2027-03-01', '', 'FORECAST', '中信证券', 9.4500),
  ('lic-lc', '2027-04-01', '', 'FORECAST', '中信证券', 9.6000),
  ('lic-lc', '2027-05-01', '', 'FORECAST', '中信证券', 9.8000),
  ('lic-lc', '2027-06-01', '', 'FORECAST', '中信证券', 10.0000),
  ('lic-lc', '2026-12-01', '', 'FORECAST', 'SMM 上海有色网', 8.7500),
  ('lic-lc', '2027-01-01', '', 'FORECAST', 'SMM 上海有色网', 8.8500),
  ('lic-lc', '2027-02-01', '', 'FORECAST', 'SMM 上海有色网', 9.0000),
  ('lic-lc', '2027-03-01', '', 'FORECAST', 'SMM 上海有色网', 9.1000),
  ('lic-lc', '2027-04-01', '', 'FORECAST', 'SMM 上海有色网', 9.2500),
  ('lic-lc', '2027-05-01', '', 'FORECAST', 'SMM 上海有色网', 9.4000),
  ('lic-lc', '2027-06-01', '', 'FORECAST', 'SMM 上海有色网', 9.5500),
  ('lic-lc', '2026-12-01', '', 'FORECAST', '鑫椤资讯', 8.8500),
  ('lic-lc', '2027-01-01', '', 'FORECAST', '鑫椤资讯', 9.0500),
  ('lic-lc', '2027-02-01', '', 'FORECAST', '鑫椤资讯', 9.4500),
  ('lic-lc', '2027-03-01', '', 'FORECAST', '鑫椤资讯', 9.9000),
  ('lic-lc', '2027-04-01', '', 'FORECAST', '鑫椤资讯', 10.3500),
  ('lic-lc', '2027-05-01', '', 'FORECAST', '鑫椤资讯', 10.7000),
  ('lic-lc', '2027-06-01', '', 'FORECAST', '鑫椤资讯', 11.1000);

-- 2.3 增长信号序列（INTERNAL 口径，避免混入外部市场指标订阅候选）
INSERT INTO cp_indicator_series
  (`code`, `name`, `unit`, `data_scope`, `source_name`, `latest_value`, `mom_change`, `methodology_note`) VALUES
  ('growth-mena',  '中东非储能装机增速',      '%', 'INTERNAL', '演示数据', 40.5000, 3.20,  '中东非区域储能装机量同比增速（演示口径）'),
  ('growth-aidc',  'AIDC 数据中心配储需求增速', '%', 'INTERNAL', '演示数据', 68.0000, 5.00,  'AI 数据中心（AIDC）配套储能需求同比增速（演示口径）'),
  ('growth-cube',  '6.25MWh 大单出货占比增速',  '%', 'INTERNAL', '演示数据', 36.7000, 2.80,  '6.25MWh 单箱大单出货占比同比增速（演示口径）');

INSERT INTO cp_indicator_point (`series_code`, `point_date`, `subject`, `value_type`, `org`, `value`) VALUES
  ('growth-mena', '2025-12-01', '', 'ACTUAL', '', 12.0000),
  ('growth-mena', '2026-01-01', '', 'ACTUAL', '', 14.5000),
  ('growth-mena', '2026-02-01', '', 'ACTUAL', '', 16.2000),
  ('growth-mena', '2026-03-01', '', 'ACTUAL', '', 18.0000),
  ('growth-mena', '2026-04-01', '', 'ACTUAL', '', 20.4000),
  ('growth-mena', '2026-05-01', '', 'ACTUAL', '', 22.8000),
  ('growth-mena', '2026-06-01', '', 'ACTUAL', '', 25.5000),
  ('growth-mena', '2026-07-01', '', 'ACTUAL', '', 28.2000),
  ('growth-mena', '2026-08-01', '', 'ACTUAL', '', 30.8000),
  ('growth-mena', '2026-09-01', '', 'ACTUAL', '', 33.5000),
  ('growth-mena', '2026-10-01', '', 'ACTUAL', '', 36.8000),
  ('growth-mena', '2026-11-01', '', 'ACTUAL', '', 40.5000),
  ('growth-aidc', '2025-12-01', '', 'ACTUAL', '', 20.0000),
  ('growth-aidc', '2026-01-01', '', 'ACTUAL', '', 24.0000),
  ('growth-aidc', '2026-02-01', '', 'ACTUAL', '', 28.5000),
  ('growth-aidc', '2026-03-01', '', 'ACTUAL', '', 33.0000),
  ('growth-aidc', '2026-04-01', '', 'ACTUAL', '', 37.5000),
  ('growth-aidc', '2026-05-01', '', 'ACTUAL', '', 42.0000),
  ('growth-aidc', '2026-06-01', '', 'ACTUAL', '', 46.5000),
  ('growth-aidc', '2026-07-01', '', 'ACTUAL', '', 51.0000),
  ('growth-aidc', '2026-08-01', '', 'ACTUAL', '', 56.0000),
  ('growth-aidc', '2026-09-01', '', 'ACTUAL', '', 60.0000),
  ('growth-aidc', '2026-10-01', '', 'ACTUAL', '', 64.0000),
  ('growth-aidc', '2026-11-01', '', 'ACTUAL', '', 68.0000),
  ('growth-cube', '2025-12-01', '', 'ACTUAL', '', 5.0000),
  ('growth-cube', '2026-01-01', '', 'ACTUAL', '', 8.0000),
  ('growth-cube', '2026-02-01', '', 'ACTUAL', '', 11.0000),
  ('growth-cube', '2026-03-01', '', 'ACTUAL', '', 14.5000),
  ('growth-cube', '2026-04-01', '', 'ACTUAL', '', 18.0000),
  ('growth-cube', '2026-05-01', '', 'ACTUAL', '', 21.5000),
  ('growth-cube', '2026-06-01', '', 'ACTUAL', '', 25.0000),
  ('growth-cube', '2026-07-01', '', 'ACTUAL', '', 28.0000),
  ('growth-cube', '2026-08-01', '', 'ACTUAL', '', 30.5000),
  ('growth-cube', '2026-09-01', '', 'ACTUAL', '', 32.8000),
  ('growth-cube', '2026-10-01', '', 'ACTUAL', '', 34.9000),
  ('growth-cube', '2026-11-01', '', 'ACTUAL', '', 36.7000);

-- 2.4 机构预测表现（3 条演示，对齐设计稿）
INSERT INTO cp_forecast_accuracy (`org_name`, `stance`, `correct_count`, `wrong_count`, `accuracy_pct`, `eval_period`, `is_demo`, `source_name`) VALUES
  ('SMM',       '看涨', 21, 4, 79.20, '近12个月', 1, '演示数据'),
  ('鑫椤资讯',  '看跌', 19, 5, 79.20, '近12个月', 1, '演示数据'),
  ('中信证券',  '看跌', 18, 6, 75.00, '近12个月', 1, '演示数据');

-- 2.5 重点储能项目机会：8 条重点（高关注、近期）+ 318 条批量填充 = 326 个
INSERT INTO cp_project (`project_name`, `country`, `scenario`, `capacity_mwh`, `stage`, `attention`, `event_date`, `is_demo`, `source_name`) VALUES
  ('沙特 Redstone 独立储能一期',            '沙特',     '电网侧',   1500.0, '已中标', 986, '2026-11-22', 1, '演示数据'),
  ('澳大利亚 Waratah Super Battery 二期',   '澳大利亚', '电网侧',    850.0, '招标中', 742, '2026-11-19', 1, '演示数据'),
  ('德州 ERCOT AIDC 配套储能群项目',        '美国',     '数据中心',  620.0, '在建',   715, '2026-11-17', 1, '演示数据'),
  ('江苏 2026 年电网侧独立储能清单（第一批）', '中国',    '电网侧',   2100.0, '规划中', 658, '2026-11-05', 1, '演示数据'),
  ('智利 Atacama 光储一体化项目',           '智利',     '电网侧',    800.0, '规划中', 402, '2026-11-12', 1, '演示数据'),
  ('德国南部工商储聚合平台一期',            '德国',     '工商业',    120.0, '已中标', 388, '2026-11-10', 1, '演示数据'),
  ('南非矿业离网微网储能集群',              '南非',     '离网微网',  260.0, '招标中', 356, '2026-11-08', 1, '演示数据'),
  ('土耳其 TEIAS 输电网侧配套储能',         '土耳其',   '电网侧',    500.0, '招标中', 297, '2026-11-02', 1, '演示数据');

INSERT INTO cp_project (`project_name`, `country`, `scenario`, `capacity_mwh`, `stage`, `attention`, `event_date`, `is_demo`, `source_name`)
WITH RECURSIVE seq(n) AS (
  SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 318
)
SELECT
  CONCAT(
    ELT(1 + (n % 12), '沙特', '澳大利亚', '美国', '中国', '德国', '英国', '智利', '巴西', '南非', '土耳其', '印度', '菲律宾'),
    ' ',
    ELT(1 + (n % 8), '独立储能电站', '光储一体化', '共享储能', '数据中心配套储能', '工商业储能', '离网微网储能', '调频储能', '新能源配储'),
    '项目'
  ),
  ELT(1 + (n % 12), '沙特', '澳大利亚', '美国', '中国', '德国', '英国', '智利', '巴西', '南非', '土耳其', '印度', '菲律宾'),
  ELT(1 + (n % 8), '电网侧', '工商业', '数据中心', '离网微网', '电网侧', '工商业', '数据中心', '电网侧'),
  50 + (n * 37 % 1451),
  ELT(1 + (n % 5), '规划中', '招标中', '已中标', '在建', '已投运'),
  20 + (n * 13 % 260),
  DATE_SUB('2026-11-25', INTERVAL (n % 170) DAY),
  1,
  '演示数据'
FROM seq;
