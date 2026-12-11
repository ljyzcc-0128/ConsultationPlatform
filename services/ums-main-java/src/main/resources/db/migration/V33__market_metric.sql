-- ============================================================
-- V33 分析中心·市场指标时序表（装机/价格/预测的真实基线）
-- 依据：分析中心两页_结果反推爬虫补齐设计_v1.0.md §5 数据契约
--        分析中心_爬虫结果契约_v1.0.md §2.3 r_market_metric
--        信源与供应链_20工作日排期.docx 行#12「cp_market_metric 指标表 + 指标采集通道」D1–D4
-- 用途：为「市场规模与趋势」页的「装机趋势」「市场规模预测」卡提供真实时序基线
--   （现状 trend 由 cp_competitor_event 容量月度聚合，forecast 由 AI 卡片生成；本表补齐权威口径）。
-- 口径：region/segment 与后端 MarketQueryServiceImpl.normalizeRegion、前端 SEGMENTS 全局一致；
--   region 全球用 global，segment 全市场留空串；metric_code/unit 枚举见列注释（契约冻结）。
-- 写入：走统一采集通道 POST /internal/ingest（kind=market_metric），按唯一键幂等 upsert。
-- 与其他表关系：独立于 cp_indicator_series/cp_indicator_point（后者为原材料行情序列，
--   主体/单位口径不同），不复用不做外键。
-- ============================================================

CREATE TABLE `cp_market_metric` (
  `id`          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `region`      VARCHAR(32)   NOT NULL DEFAULT ''  COMMENT '区域（normalizeRegion 同口径：中国/美国/欧洲/亚太/中东非/拉美/其他；全球用 global）',
  `segment`     VARCHAR(16)   NOT NULL DEFAULT ''  COMMENT '细分（大储/工商储/户储；全市场口径留空）',
  `metric_code` VARCHAR(32)   NOT NULL              COMMENT '指标编码：installed_gwh 新增装机 / price_usd_kwh 价格 / forecast_gwh 预测装机',
  `period`      VARCHAR(16)   NOT NULL              COMMENT '期间：YYYY（年度）或 YYYY-MM（月度）',
  `value`       DECIMAL(16,4) NOT NULL              COMMENT '指标值',
  `unit`        VARCHAR(32)   NOT NULL              COMMENT '单位（与 metric_code 对应）：GWh / USD_per_kWh',
  `direction`   VARCHAR(8)    NOT NULL DEFAULT ''   COMMENT '方向：up/down/flat（价格类等可选，无则空串）',
  `is_forecast` TINYINT       NOT NULL DEFAULT 0    COMMENT '是否预测值 1=是（配合 metric_code=forecast_gwh）',
  `source_code` VARCHAR(32)   NOT NULL              COMMENT '信源编码（如 INT-11 IRENA / P-09 S&P）',
  `source_url`  VARCHAR(500)  NULL                  COMMENT '溯源链接（报告/数据集页）',
  `is_demo`     TINYINT       NOT NULL DEFAULT 0    COMMENT '演示数据标记 1=是',
  `crawled_at`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '采集/入库时间 UTC',
  `created_at`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间 UTC',
  `updated_at`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间 UTC',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_metric_identity` (`source_code`, `metric_code`, `region`, `segment`, `period`, `is_forecast`),
  KEY `idx_metric_period` (`metric_code`, `period`),
  KEY `idx_region` (`region`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='市场指标时序（装机/价格/预测，分析中心真实基线）';
