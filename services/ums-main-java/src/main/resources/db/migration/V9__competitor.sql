-- ============================================================
-- V9：分析中心·行业与竞品（竞品页）数据层
-- 四张表：
--   cp_competitor      关注企业（重点对标名单，后台可维护）
--   cp_competitor_event 竞对动态（事件类型 + 重要度，关联 cp_news 溯源）
--   cp_shipment_stat   出货/份额统计（企业 × 年度 × 细分市场）
--   cp_product_spec    产品对标（企业 × 产品 × 细分，容量/效率/技术路线）
-- 全部带 is_demo（演示数据标记）与 source_name（数据来源溯源）。
-- 种子数据为演示口径（is_demo=1），后续由 AI 实体打标管道与后台维护替换。
-- ============================================================

-- 1. 关注企业
CREATE TABLE `cp_competitor` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `name`         VARCHAR(64)  NOT NULL COMMENT '企业名称',
  `logo_url`     VARCHAR(255) NULL COMMENT 'Logo 图片地址（null=前端首字母占位）',
  `is_key`       TINYINT      NOT NULL DEFAULT 1 COMMENT '是否重点对标企业 1=是 0=否',
  `segments`     VARCHAR(128) NULL COMMENT '覆盖细分市场（JSON 字符串数组，如 ["大储","工商储"]）',
  `status`       VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE（跟踪中）/PAUSED（暂停跟踪）',
  `is_demo`      TINYINT      NOT NULL DEFAULT 0 COMMENT '演示数据标记 1=是',
  `source_name`  VARCHAR(128) NULL COMMENT '数据来源名称（溯源）',
  `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='竞品关注企业';

-- 2. 竞对动态
CREATE TABLE `cp_competitor_event` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `competitor_id` BIGINT       NOT NULL COMMENT '关联 cp_competitor.id',
  `event_type`    VARCHAR(32)  NOT NULL COMMENT '事件类型：新品发布/技术突破/市场拓展/产能布局/经营动态',
  `title`         VARCHAR(255) NOT NULL COMMENT '动态标题',
  `summary`       VARCHAR(512) NULL COMMENT '动态摘要',
  `importance`    VARCHAR(8)   NOT NULL DEFAULT 'P3' COMMENT '重要度 P1/P2/P3（P1=重大动态）',
  `event_date`    DATE         NULL COMMENT '事件日期',
  `news_id`       VARCHAR(64)  NULL COMMENT '关联 cp_news.article_id（溯源，演示数据可为空）',
  `is_demo`       TINYINT      NOT NULL DEFAULT 0 COMMENT '演示数据标记 1=是',
  `source_name`   VARCHAR(128) NULL COMMENT '数据来源名称（溯源）',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_competitor_date` (`competitor_id`, `event_date`),
  KEY `idx_event_type` (`event_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='竞对动态';

-- 3. 出货/份额统计
CREATE TABLE `cp_shipment_stat` (
  `id`               BIGINT        NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `competitor_id`    BIGINT        NULL COMMENT '关联 cp_competitor.id（"其他"汇总行可为空）',
  `company_name`     VARCHAR(64)   NOT NULL COMMENT '企业名称（含"其他/全球合计"汇总行，展示用冗余）',
  `stat_year`        INT           NOT NULL COMMENT '统计年度',
  `segment`          VARCHAR(16)   NOT NULL DEFAULT '总体' COMMENT '细分市场：总体/户储/工商储/大储',
  `shipment_gwh`     DECIMAL(10,2) NULL COMMENT '出货量（GWh）',
  `market_share_pct` DECIMAL(5,2)  NULL COMMENT '市场份额（%）',
  `yoy_pct`          DECIMAL(6,2)  NULL COMMENT '同比增速（%）',
  `is_demo`          TINYINT       NOT NULL DEFAULT 0 COMMENT '演示数据标记 1=是',
  `source_name`      VARCHAR(128)  NULL COMMENT '数据来源名称（如 CNESA/SNE Research，演示为示例）',
  `created_at`       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_year_segment` (`stat_year`, `segment`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='竞品出货/份额统计';

-- 4. 产品对标
CREATE TABLE `cp_product_spec` (
  `id`                 BIGINT        NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `competitor_id`      BIGINT        NOT NULL COMMENT '关联 cp_competitor.id',
  `product_name`       VARCHAR(128)  NOT NULL COMMENT '产品名称',
  `segment`            VARCHAR(16)   NOT NULL DEFAULT '大储' COMMENT '细分市场：大储/工商储/户储',
  `capacity_value`     DECIMAL(10,3) NULL COMMENT '容量数值（配合 capacity_unit）',
  `capacity_unit`      VARCHAR(8)    NULL COMMENT '容量单位：MWh/kWh',
  `efficiency_pct`     DECIMAL(5,2)  NULL COMMENT '系统效率（%）',
  `tech_route`         VARCHAR(128)  NULL COMMENT '技术路线（如 液冷温控/构网型）',
  `safety_plan`        VARCHAR(255)  NULL COMMENT '安全方案',
  `core_selling_point` VARCHAR(255)  NULL COMMENT '核心卖点',
  `product_image`      VARCHAR(255)  NULL COMMENT '产品图地址（null=前端不展示图片）',
  `is_demo`            TINYINT       NOT NULL DEFAULT 0 COMMENT '演示数据标记 1=是',
  `source_name`        VARCHAR(128)  NULL COMMENT '数据来源名称（溯源）',
  `created_at`         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_segment` (`segment`),
  KEY `idx_competitor` (`competitor_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='竞品产品对标';

-- ============================================================
-- 演示种子数据（is_demo=1）
-- ============================================================

INSERT INTO cp_competitor (`name`, `logo_url`, `is_key`, `segments`, `status`, `is_demo`, `source_name`) VALUES
  ('宁德时代', NULL, 1, '["大储","工商储"]',   'ACTIVE', 1, '演示数据'),
  ('阳光电源', NULL, 1, '["大储","工商储","户储"]', 'ACTIVE', 1, '演示数据'),
  ('比亚迪',   NULL, 1, '["大储","工商储"]',   'ACTIVE', 1, '演示数据'),
  ('特斯拉',   NULL, 1, '["大储","户储"]',     'ACTIVE', 1, '演示数据'),
  ('思格新能源', NULL, 1, '["户储","工商储"]', 'ACTIVE', 1, '演示数据');

INSERT INTO cp_shipment_stat (`competitor_id`, `company_name`, `stat_year`, `segment`, `shipment_gwh`, `market_share_pct`, `yoy_pct`, `is_demo`, `source_name`) VALUES
  (NULL, '全球合计', 2026, '总体', 112.40, 100.00, NULL, 1, '演示数据'),
  (1, '宁德时代',   2026, '总体', 27.90, 24.80, 33.10, 1, '演示数据'),
  (2, '阳光电源',   2026, '总体', 17.50, 15.60, 41.80, 1, '演示数据'),
  (3, '比亚迪',     2026, '总体', 12.60, 11.20, 28.90, 1, '演示数据'),
  (4, '特斯拉',     2026, '总体', 12.80, 7.80,  18.70, 1, '演示数据'),
  (5, '思格新能源', 2026, '总体', 5.10,  4.50,  56.30, 1, '演示数据'),
  (NULL, '其他',    2026, '总体', 36.50, 36.10, NULL,  1, '演示数据');

INSERT INTO cp_product_spec (`competitor_id`, `product_name`, `segment`, `capacity_value`, `capacity_unit`, `efficiency_pct`, `tech_route`, `safety_plan`, `core_selling_point`, `is_demo`, `source_name`) VALUES
  (1, 'EnerC+',        '大储', 6.250, 'MWh', 98.60, '液冷温控、构网型', '全氟己酮+水消防双重灭火，电芯级 thermal 隔离', '5 年零衰减承诺，单箱能量密度业内领先', 1, '演示数据'),
  (2, 'PowerTitan 2.0', '大储', 6.250, 'MWh', 98.50, '液冷温控、构网型', '三级消防体系（Pack-舱-站），浸没式可选', '全站一体化集成（Station Integrated），交钥匙交付', 1, '演示数据'),
  (3, 'MC Cube',        '大储', 5.000, 'MWh', 99.10, '液冷温控', '刀片电芯本征安全 + 热失控定向排烟', 'CTIS 智能电芯级监控，刀片电芯长寿命', 1, '演示数据'),
  (4, 'PowerStack',     '大储', 5.000, 'MWh', 99.30, '液冷温控、构网型', '整柜级气体消防 + 泄爆设计', 'Cybersecurity 网络安全认证齐全，北美市场准入优势', 1, '演示数据');

-- 竞对动态（演示：宁德 8 条/3 项产品迭代、阳光 12 条/4 项市场拓展、比亚迪 7 条/2 项产能布局、思格 6 条/2 项新品发布）
INSERT INTO cp_competitor_event (`competitor_id`, `event_type`, `title`, `summary`, `importance`, `event_date`, `is_demo`, `source_name`) VALUES
  -- 宁德时代（8 条，其中 3 条产品迭代：技术突破/新品发布）
  (1, '技术突破', '宁德时代发布第五代储能电芯，循环寿命突破 15000 次', '新一代大容量储能电芯宣称日历寿命 15 年，能量密度提升 8%，已开始向头部集成商送样。', 'P1', '2026-11-18', 1, '演示数据'),
  (1, '新品发布', 'EnerC+ 6.25MWh 集装箱系统海外批量交付', '面向欧美大储市场的 EnerC+ 系统完成海外首批批量交付，系统效率宣称 98.6%。', 'P1', '2026-11-05', 1, '演示数据'),
  (1, '技术突破', '宁德时代构网型储能系统通过电网适配性测试', '构网型（Grid Forming）方案在国内多个高新能源渗透率省级电网通过并网测试。', 'P2', '2026-10-22', 1, '演示数据'),
  (1, '市场拓展', '宁德时代与欧洲能源集团签署 4GWh 储能供货协议', '协议覆盖 2027-2028 年交付窗口，为欧洲大储市场单体最大订单之一。', 'P2', '2026-10-15', 1, '演示数据'),
  (1, '产能布局', '宁德时代洛阳储能电芯基地二期投产', '二期规划产能 20GWh/年，重点供应国内大储与出口订单。', 'P3', '2026-09-28', 1, '演示数据'),
  (1, '经营动态', '宁德时代前三季度储能业务营收同比增长 41%', '储能电池出货量位居全球第一，毛利率环比提升。', 'P3', '2026-09-20', 1, '演示数据'),
  (1, '市场拓展', '宁德时代参与澳大利亚 2.4GWh 独立储能项目投标', '与当地开发商联合投标，采用 EnerC+ 系统方案。', 'P3', '2026-09-12', 1, '演示数据'),
  (1, '经营动态', '宁德时代上调 2026 年储能电芯出货指引', '公司将全年储能电芯出货指引上调至 90GWh 以上。', 'P2', '2026-09-02', 1, '演示数据'),
  -- 阳光电源（12 条，其中 4 条市场拓展为 P1/P2 重点）
  (2, '市场拓展', '阳光电源中标沙特 7.8GWh 独立储能项目', '全球最大单体储能订单之一，采用 PowerTitan 2.0 全站一体化方案。', 'P1', '2026-11-20', 1, '演示数据'),
  (2, '市场拓展', '阳光电源欧洲大储订单累计突破 10GWh', '德国、意大利、西班牙多国并网，本地化服务团队扩编。', 'P1', '2026-11-12', 1, '演示数据'),
  (2, '新品发布', 'PowerTitan 2.0 全站一体化系统全球发布', '6.25MWh 单箱容量，交钥匙交付模式，宣称系统效率 98.5%。', 'P1', '2026-10-30', 1, '演示数据'),
  (2, '市场拓展', '阳光电源进入菲律宾 1.2GWh 储能框架协议供应商名录', '框架协议覆盖未来三年独立储能与微网项目。', 'P2', '2026-10-18', 1, '演示数据'),
  (2, '技术突破', '阳光电源发布新一代构网型储能变流器', '支持 2.5 倍无功过载与毫秒级惯量响应，面向弱电网场景。', 'P2', '2026-10-08', 1, '演示数据'),
  (2, '经营动态', '阳光电源前三季度储能系统出货同比增长 68%', '储能业务占公司营收比重首次超过 40%。', 'P2', '2026-09-26', 1, '演示数据'),
  (2, '市场拓展', '阳光电源签约智利 800MWh 光储一体化项目', '配套光伏电站的储能系统将于 2027 年分批交付。', 'P2', '2026-09-15', 1, '演示数据'),
  (2, '产能布局', '阳光电源泰国产能扩建，瞄准北美与东南亚市场', '泰国基地储能系统集成产能扩至 10GW/年，规避贸易壁垒。', 'P3', '2026-09-08', 1, '演示数据'),
  (2, '技术突破', '阳光电源储能系统通过 UL9540A 大尺度火情测试', '为北美市场准入与保险费率谈判提供支撑。', 'P3', '2026-08-30', 1, '演示数据'),
  (2, '市场拓展', '阳光电源与澳大利亚开发商签署 2GWh 长期供货协议', '覆盖 2027-2029 年交付，含运维与融资配套方案。', 'P2', '2026-08-22', 1, '演示数据'),
  (2, '经营动态', '阳光电源储能业务毛利率环比提升至 36.5%', '受益于海外高毛利订单占比提升与一体化交付模式。', 'P3', '2026-08-12', 1, '演示数据'),
  (2, '新品发布', '阳光电源工商储新品 PowerMerchant 发布', '面向工商业场景的液冷一体柜，主打 20 尺柜 418kWh 高集成度。', 'P3', '2026-08-02', 1, '演示数据'),
  -- 比亚迪（7 条，其中 2 条产能布局重点）
  (3, '产能布局', '比亚迪常州储能电芯基地三期开建', '三期规划 15GWh/年，2027 年中投产，主打刀片储能电芯。', 'P1', '2026-11-15', 1, '演示数据'),
  (3, '产能布局', '比亚迪宣布在匈牙利建设首个海外储能系统集成的工厂', '辐射欧洲大储市场，规划系统集成产能 5GW/年。', 'P1', '2026-10-25', 1, '演示数据'),
  (3, '新品发布', 'MC Cube 大储系统获国内央集采大单', '5MWh 魔方系统在国内多个省级电网集采中中标。', 'P2', '2026-10-12', 1, '演示数据'),
  (3, '市场拓展', '比亚迪储能业务进入巴西政府采购目录', '首批 500MWh 微电网储能项目落地亚马逊离网地区。', 'P2', '2026-09-30', 1, '演示数据'),
  (3, '技术突破', '比亚迪刀片储能电芯通过针刺复合测试', '宣称本征安全 + 定向排烟双保险，热失控不起火。', 'P3', '2026-09-18', 1, '演示数据'),
  (3, '经营动态', '比亚迪储能电芯对外销售占比提升至 35%', '从自供为主转向外供，与多家第三方集成商建立合作。', 'P3', '2026-09-05', 1, '演示数据'),
  (3, '市场拓展', '比亚迪参与中东 3GWh 独立储能项目投标', '与当地 EPC 联合投标，采用 MC Cube 系统方案。', 'P3', '2026-08-25', 1, '演示数据'),
  -- 思格新能源（6 条，其中 2 条新品发布重点）
  (5, '新品发布', '思格新能源发布 SigenStor 户储新品 AI-Stack 系列', '搭载自研 AI 能量管理，宣称自发自用率提升至 90%。', 'P1', '2026-11-10', 1, '演示数据'),
  (5, '新品发布', '思格新能源工商储一体柜 SigenStore 落地欧洲首发', '模块化五合一集成设计，面向欧洲工商储市场。', 'P1', '2026-10-20', 1, '演示数据'),
  (5, '市场拓展', '思格新能源德国市占率进入户储前三', '凭借模块化设计与安装便利性快速抢占市场。', 'P2', '2026-10-05', 1, '演示数据'),
  (5, '市场拓展', '思格新能源签约意大利 300MWh 工商储分销协议', '与当地头部分销商合作，覆盖南欧工商储市场。', 'P2', '2026-09-22', 1, '演示数据'),
  (5, '技术突破', '思格新能源发布光储充一体 AI 调度算法', '算法可根据电价与天气预测动态优化充放电策略。', 'P3', '2026-09-10', 1, '演示数据'),
  (5, '经营动态', '思格新能源完成 Pre-IPO 轮融资', '募资用于海外渠道扩张与工商储产能建设。', 'P3', '2026-08-28', 1, '演示数据');
