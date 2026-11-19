-- ============================================================
-- V1 完整初始化迁移（由原 V1~V14 共 14 个迁移文件合并，2026-11-18）
-- 说明：MySQL 8.0+；utf8mb4；时间统一UTC（展示层按用户时区转换）
-- 注意：已有数据库的 flyway_schema_history 若已记录 V1~V14，切换本文件前
--       需清理迁移历史表或重建数据库；全新数据库直接由 Flyway 执行即可。
-- 生产部署：已移除演示种子数据（指标模拟点/库存看板/贸易物流/供应商动态/
--       采集任务记录），保留信源配置（cp_source）与默认 admin 用户种子。
-- ============================================================

-- ============================================================
-- V1 初始迁移：cp_ 前缀四表 + 5 个 POC 信源种子
-- 依据：BESS_ESG_News_Crawler_Source_Config_V1.0.xlsx
--       「Source字段定义」「News Object字段定义」两个 sheet
-- 来源：储能资讯平台一期建表SQL_cp_v1.0.sql（用户已核对确认）
-- 说明：MySQL 8.0+；utf8mb4；时间统一UTC（展示层按用户时区转换）
-- ============================================================

-- 1. cp_source 信源配置表（17字段全覆盖）
CREATE TABLE `cp_source` (
  `source_id`       VARCHAR(32)  NOT NULL COMMENT '数据源唯一ID，如 CN-01；创建后保持稳定',
  `source_name`     VARCHAR(128) NOT NULL COMMENT '数据源显示名称',
  `region`          VARCHAR(64)  NOT NULL COMMENT '数据源主要覆盖区域（媒体覆盖范围，不等于文章所属区域）',
  `source_type`     VARCHAR(64)  NOT NULL COMMENT '来源类型，如 行业媒体/政策聚合；后续类型走统一字典',
  `entry_url`       VARCHAR(768) NOT NULL COMMENT '抓取起始入口（保留配置给定URL，请求时可去utm_*）',
  `crawl_enabled`   TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用调度：界面启用=true，停用=false；不代表页面适配完成',
  `crawl_frequency` VARCHAR(32)  NOT NULL DEFAULT '1/day' COMMENT '调度频率；调度时区 Asia/Shanghai',
  `priority`        VARCHAR(8)   NOT NULL DEFAULT 'P1' COMMENT 'P0=最高/P1=常规/P2=低；指开发调度优先级，不等于文章重要性',
  `pagination`      TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否遍历列表分页；停止条件：无下一页/无新增链接/达上限',
  `fetch_detail`    TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否抓取文章详情（正文/日期/作者/元数据）',
  `date_filter`     TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否按发布日期筛选；发布日期缺失保留并待审，不用抓取时间替代',
  `language`        VARCHAR(16)  NOT NULL COMMENT '默认来源语言（BCP 47）；文章实际语言以检测结果为准',
  `category`        JSON         NULL COMMENT '来源主题标签，如 ["BESS","Power Market"]；走统一主题字典',
  `last_crawl_time` DATETIME     NULL COMMENT '上次完整成功抓取时间(UTC)；失败或部分成功不覆盖',
  `crawl_status`    VARCHAR(20)  NOT NULL DEFAULT 'NotRun' COMMENT 'NotRun/Running/Success/PartialSuccess 等',
  `remark`          TEXT         NULL COMMENT '来源适配备注：特殊规则、访问限制、联调说明',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`source_id`),
  KEY `idx_crawl_enabled_priority` (`crawl_enabled`, `priority`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='信源配置表';

-- 2. cp_news 资讯主表（窄表，不含正文与分析字段）
CREATE TABLE `cp_news` (
  `article_id`           CHAR(36)      NOT NULL COMMENT '文章唯一标识UUID；系统生成不可变；重抓更新原记录不新建',
  `source_id`            VARCHAR(32)   NOT NULL COMMENT '抓取来源ID，外键指向cp_source',
  `source_name`          VARCHAR(128)  NOT NULL COMMENT '来源名称快照（采集时复制保留，关联以source_id为准）',
  `title`                VARCHAR(512)  NOT NULL COMMENT '原文标题；保留原文语言，仅清除多余空白，不改写事实',
  `original_url`         VARCHAR(768)  NOT NULL COMMENT '实际详情页URL（非列表入口）；已去跟踪参数',
  `url_hash`             CHAR(64)      NOT NULL COMMENT '规范化URL的SHA-256（同源判重的唯一键落点，绕开URL索引长度限制）',
  `publish_date`         DATE          NULL COMMENT '原文发布日期YYYY-MM-DD（发布地日历日）；不得用更新时间或采集时间替代',
  `publish_time`         DATETIME      NULL COMMENT '发布精确时间UTC（超集字段：爬虫消息含完整ISO datetime，精度高于date）',
  `crawl_date`           DATETIME      NOT NULL COMMENT '最近一次成功采集本文的时间UTC；重抓成功时更新',
  `author`               VARCHAR(128)  NULL COMMENT '原文作者/署名机构；仅明确署名，无署名为NULL，不自动填网站名',
  `country`              JSON          NULL COMMENT '新闻涉及国家/辖区，ISO 3166-1 alpha-2，如["CN"]；EU为扩展值',
  `region`               JSON          NULL COMMENT '新闻涉及地理区域，如 China/Europe/North America',
  `language`             VARCHAR(16)   NOT NULL DEFAULT 'zh-CN' COMMENT '文章实际语言（BCP 47，按正文检测；超集字段，来自消息契约）',
  `category`             JSON          NULL COMMENT '一级主题分类，与source.category同字典；按文章内容分类',
  `sub_category`         JSON          NULL COMMENT '二级专业主题，如 DA/ID/BM/FCR/aFRR/mFRR/RR/Capacity Market',
  `summary`              TEXT          NULL COMMENT '中文摘要（三段式）；审核通过必填',
  `duplicate_group_id`   VARCHAR(64)   NULL COMMENT '跨源同事件/同内容聚类ID；同组共用；保留各来源文章，未归组为NULL',
  `manual_review_status` VARCHAR(20)   NOT NULL DEFAULT 'Pending' COMMENT '人工审核状态：Pending/NeedsReview/Approved/Rejected',
  `task_id`              VARCHAR(64)   NULL COMMENT '采集任务溯源（raw.item.fetched消息task_id；超集字段）',
  `created_at`           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次入库时间UTC',
  `updated_at`           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`article_id`),
  UNIQUE KEY `uk_source_urlhash` (`source_id`, `url_hash`),
  KEY `idx_publish_date` (`publish_date`),
  KEY `idx_source_date` (`source_id`, `publish_date`),
  KEY `idx_review_status` (`manual_review_status`),
  KEY `idx_dup_group` (`duplicate_group_id`),
  FULLTEXT KEY `ft_title_summary` (`title`, `summary`) WITH PARSER ngram,
  CONSTRAINT `fk_news_source` FOREIGN KEY (`source_id`) REFERENCES `cp_source` (`source_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='资讯主表';

-- 3. cp_news_content 正文表（1:1 共享主键）
CREATE TABLE `cp_news_content` (
  `news_id`    CHAR(36)   NOT NULL COMMENT '资讯article_id（1:1）',
  `body`       MEDIUMTEXT NULL COMMENT '清洗后原文正文：保留段落/数字/单位，去除导航广告；提取失败为NULL并置待审',
  `created_at` DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at` DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`news_id`),
  CONSTRAINT `fk_content_news` FOREIGN KEY (`news_id`)
    REFERENCES `cp_news` (`article_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='资讯正文表';

-- 4. cp_news_analysis 政策与影响分析表（1:1，审核通过/AI加工后填充）
CREATE TABLE `cp_news_analysis` (
  `news_id`              CHAR(36)      NOT NULL COMMENT '资讯article_id（1:1）',
  `policy_status`        VARCHAR(32)   NULL COMMENT '政策状态：Proposed/Draft/Consultation/Announced等（政策类审核必填）',
  `policy_name`          VARCHAR(512)  NULL COMMENT '政策正式名称（官方原名）；不明确为NULL，不把新闻标题当政策名',
  `issuing_authority`    JSON          NULL COMMENT '发布/制定机构；联合发布多值；不得把转载媒体当发布机构',
  `effective_date`       DATE          NULL COMMENT '政策生效日期YYYY-MM-DD；仅填明确生效日，不用通过日/发布日替代',
  `bess_relevance`       TEXT          NULL COMMENT '对BESS的影响分析（需求/收益机制/并网/市场准入；标明明确规定/合理推断/行业判断）',
  `jinko_ess_relevance`  TEXT          NULL COMMENT '对Jinko ESS的影响分析（系统集成商及设备商视角：PCS/EMS/BMS、认证、供应链、合规）',
  `importance_score`     TINYINT UNSIGNED NULL COMMENT '重要性分数0-100；评分规则版本化；NULL=未评分（0≠NULL）',
  `ai_model`             VARCHAR(64)   NULL COMMENT 'AI加工模型及版本（溯源用；超集字段）',
  `created_at`           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`news_id`),
  KEY `idx_policy_status` (`policy_status`),
  CONSTRAINT `fk_analysis_news` FOREIGN KEY (`news_id`)
    REFERENCES `cp_news` (`article_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='政策与影响分析表';

-- 5. 种子数据：5个POC信源（来自xlsx「数据源配置」sheet）
INSERT INTO `cp_source`
  (`source_id`, `source_name`, `region`, `source_type`, `entry_url`, `crawl_enabled`, `crawl_frequency`, `priority`, `language`, `category`, `crawl_status`, `remark`) VALUES
  ('CN-01', '中国储能网 ESCN', '中国', '行业媒体/政策聚合', 'https://www.escn.com.cn/news/564.html', 1, '1/day', 'P0', 'zh-CN', '["BESS", "Policy"]', 'NotRun', '页面为静态HTML，选择器已联调通过（2026-09-18）'),
  ('CN-02', '广东省水力和新能源发电工程学会', '中国', '行业组织/政策聚合', 'https://www.gdshe.org/list/7.html', 1, '1/day', 'P0', 'zh-CN', '["BESS", "Policy"]', 'NotRun', '静态HTML，列表+详情选择器已联调通过'),
  ('INT-01', 'Utility Dive', '海外/美国为主', '能源行业媒体', 'https://www.utilitydive.com/topic/storage/', 1, '1/day', 'P0', 'en', '["BESS", "Power Market"]', 'NotRun', 'WAF按TLS指纹拦截httpx（curl可通），需人工介入联调；注意频率限制'),
  ('INT-02', 'Energy-Storage.news', '全球', '储能行业媒体', 'https://www.energy-storage.news/category/news/', 1, '1/day', 'P0', 'en', '["BESS", "Power Market"]', 'NotRun', 'WordPress架构，选择器已联调通过'),
  ('INT-03', 'eszoneo', '全球/欧洲为主', '储能政策情报', 'https://eszoneo.com/intel/policy-updates', 1, '1/day', 'P0', 'en', '["BESS", "Policy"]', 'NotRun', '列表页JS渲染需Playwright；站点响应慢且不稳定，分页与详情选择器待联调');

-- ------------------------------------------------------------
-- 合并自 V2__ai_processing_log.sql
-- ------------------------------------------------------------
-- ============================================================
-- V2：ai_processing_log AI 加工调用记录（AI-003 可追溯）
-- 每次调用记录 provider/model/耗时/状态；输入只存 SHA-256 摘要，不存原文
-- ============================================================
CREATE TABLE `ai_processing_log` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT,
  `news_id`      CHAR(36)     NOT NULL COMMENT '资讯 article_id',
  `operation`    VARCHAR(32)  NOT NULL COMMENT '加工类型：summarize/classify/translate/extract_entities',
  `provider`     VARCHAR(32)  NOT NULL COMMENT 'AI 供应商：glm 等',
  `model`        VARCHAR(64)  NOT NULL COMMENT '模型及版本',
  `status`       VARCHAR(20)  NOT NULL COMMENT 'SUCCESS/FAILED/SKIPPED',
  `latency_ms`   INT          NULL COMMENT '调用耗时（毫秒）',
  `input_digest` CHAR(64)     NULL COMMENT '输入内容 SHA-256（溯源；不存原文）',
  `error_summary` VARCHAR(512) NULL COMMENT '失败原因摘要',
  `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_news` (`news_id`),
  KEY `idx_status_time` (`status`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI加工调用记录';

-- ------------------------------------------------------------
-- 合并自 V3__news_content_fingerprint.sql
-- ------------------------------------------------------------
-- ============================================================
-- V3：cp_news 增加内容指纹（去重聚步骤 5）
-- content_fingerprint = 归一化(标题+正文) 的 SHA-256，跨源精确判重
-- duplicate_group_id 已在 V1 定义（跨源同事件/同内容聚类，保留各来源文章）
-- ============================================================
ALTER TABLE `cp_news`
  ADD COLUMN `content_fingerprint` CHAR(64) NULL COMMENT '内容指纹：归一化(标题+正文)的SHA-256；跨源精确判重' AFTER `category`,
  ADD KEY `idx_content_fp` (`content_fingerprint`);

-- ------------------------------------------------------------
-- 合并自 V4__admin_audit.sql
-- ------------------------------------------------------------
-- ============================================================
-- V4 管理后台支撑：审计日志表 + 资讯审核意见列
-- 依据：Java后端实现指南 5.2（AOP 审计）/ 5.1 内容质量（审核通过/驳回）
-- ============================================================

-- 审计日志（写入由 AuditLogAspect 切面自动完成，业务代码只加 @Audited 注解）
CREATE TABLE `cp_audit_log` (
  `log_id`      BIGINT       NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  `operator`    VARCHAR(64)  NOT NULL DEFAULT 'local-admin' COMMENT '操作人（鉴权上下文；本地未启用鉴权时为默认值）',
  `action`      VARCHAR(64)  NOT NULL COMMENT '操作类型，如 SOURCE_UPDATE / REVIEW_APPROVE',
  `object_type` VARCHAR(64)  NOT NULL COMMENT '对象类型，如 cp_source / cp_news / dlq',
  `object_id`   VARCHAR(128) NULL COMMENT '对象ID（信源ID/文章ID/队列名等）',
  `detail`      JSON         NULL COMMENT '参数与结果摘要（截断存储）',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间UTC',
  PRIMARY KEY (`log_id`),
  KEY `idx_action` (`action`),
  KEY `idx_object` (`object_type`, `object_id`),
  KEY `idx_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='管理操作审计日志';

-- 审核意见（通过/驳回时的备注，驳回原因落这里）
ALTER TABLE `cp_news`
  ADD COLUMN `review_comment` VARCHAR(1024) NULL COMMENT '审核备注/驳回原因（管理后台操作时填写）' AFTER `manual_review_status`;

-- ------------------------------------------------------------
-- 合并自 V5__user_subscription_push.sql
-- ------------------------------------------------------------
-- ============================================================
-- V5 用户体系 + 我的情报 + 订阅推送链路
-- SSO 预留：cp_user.provider / external_id
-- 枚举码统一英文大写，前端用 *_TEXT 映射表翻译
-- ============================================================

-- 1. cp_user 用户表
CREATE TABLE `cp_user` (
  `user_id`      CHAR(36)     NOT NULL COMMENT '用户ID（UUID，系统生成）',
  `username`     VARCHAR(64)  NOT NULL COMMENT '登录用户名（LOCAL 模式唯一；SSO 模式可空）',
  `display_name` VARCHAR(128) NULL COMMENT '显示名',
  `email`        VARCHAR(255) NULL COMMENT '邮箱（推送渠道用）',
  `roles`        JSON         NOT NULL COMMENT '角色码数组，如 ["USER","ADMIN"]',
  `status`       VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
  `provider`     VARCHAR(16)  NOT NULL DEFAULT 'LOCAL' COMMENT 'LOCAL/SSO（认证来源）',
  `external_id`  VARCHAR(128) NULL COMMENT 'SSO 映射外部ID（LOCAL 为 NULL）',
  `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`user_id`),
  UNIQUE KEY `uk_username_provider` (`username`, `provider`),
  UNIQUE KEY `uk_external_provider` (`external_id`, `provider`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户表';

-- 2. cp_subscription 订阅规则表
CREATE TABLE `cp_subscription` (
  `id`                CHAR(36)     NOT NULL COMMENT '订阅规则ID（UUID）',
  `user_id`           CHAR(36)     NOT NULL,
  `subscription_type` VARCHAR(32)  NOT NULL COMMENT 'CONTENT_DOMAIN/THEME/COMPANY/KEYWORD/INDICATOR/EVENT',
  `value`             VARCHAR(512) NOT NULL COMMENT '订阅值（主题名/企业名/关键词等）',
  `frequency`         VARCHAR(16)  NOT NULL DEFAULT 'INSTANT' COMMENT 'INSTANT/DAILY/WEEKLY',
  `channel`           VARCHAR(16)  NOT NULL DEFAULT 'IN_APP' COMMENT 'IN_APP/EMAIL/WECHAT',
  `enabled`           TINYINT(1)   NOT NULL DEFAULT 1,
  `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_user` (`user_id`),
  KEY `idx_enabled_type` (`enabled`, `subscription_type`),
  CONSTRAINT `fk_sub_user` FOREIGN KEY (`user_id`) REFERENCES `cp_user`(`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户订阅规则';

-- 3. change_events 变化事件表（Feed 重大变化来源 + 详情页时间线）
CREATE TABLE `change_events` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `article_id`  CHAR(36)     NULL COMMENT '关联资讯（可空：事件可不绑文章）',
  `event_type`  VARCHAR(32)  NOT NULL COMMENT 'FIRST_DETECTED/HEAT_UP/MAJOR_CHANGE/STABLE_TRACKING',
  `detected_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '检测时间UTC',
  `description` VARCHAR(1024) NULL COMMENT '事件描述',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_article` (`article_id`),
  KEY `idx_detected` (`detected_at`),
  CONSTRAINT `fk_ce_news` FOREIGN KEY (`article_id`) REFERENCES `cp_news`(`article_id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='变化事件';

-- 4. push_tasks 推送任务表
CREATE TABLE `push_tasks` (
  `id`           CHAR(36)     NOT NULL COMMENT '任务ID（UUID）',
  `name`         VARCHAR(128) NOT NULL COMMENT '任务名称',
  `target_desc`  VARCHAR(512) NULL COMMENT '目标人群描述（展示用）',
  `channel`      VARCHAR(16)  NOT NULL COMMENT 'IN_APP/EMAIL/WECHAT',
  `frequency`    VARCHAR(16)  NOT NULL COMMENT 'INSTANT/DAILY/WEEKLY',
  `status`       VARCHAR(16)  NOT NULL DEFAULT 'RUNNING' COMMENT 'RUNNING/PAUSED/FINISHED',
  `last_sent_at` DATETIME     NULL COMMENT '上次发送时间UTC',
  `created_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='推送任务';

-- 5. push_messages 推送消息表（高追加量）
CREATE TABLE `push_messages` (
  `id`         BIGINT       NOT NULL AUTO_INCREMENT,
  `user_id`    CHAR(36)     NOT NULL,
  `task_id`    CHAR(36)     NULL,
  `article_id` CHAR(36)     NULL,
  `channel`    VARCHAR(16)  NOT NULL COMMENT 'IN_APP/EMAIL/WECHAT',
  `title`      VARCHAR(512) NOT NULL,
  `body`       TEXT         NULL,
  `sent_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间UTC',
  `status`     VARCHAR(16)  NOT NULL DEFAULT 'SENT' COMMENT 'SENT/DELIVERED/CLICKED/FAILED',
  `created_at` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_user_sent` (`user_id`, `sent_at`),
  KEY `idx_task` (`task_id`),
  CONSTRAINT `fk_pm_user` FOREIGN KEY (`user_id`) REFERENCES `cp_user`(`user_id`),
  CONSTRAINT `fk_pm_task` FOREIGN KEY (`task_id`) REFERENCES `push_tasks`(`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='推送消息';

-- 6. cp_read_status 已读状态（复合主键）
CREATE TABLE `cp_read_status` (
  `user_id`    CHAR(36) NOT NULL,
  `article_id` CHAR(36) NOT NULL,
  `read_at`    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '已读时间UTC',
  PRIMARY KEY (`user_id`, `article_id`),
  KEY `idx_user_read` (`user_id`, `read_at`),
  CONSTRAINT `fk_rs_user` FOREIGN KEY (`user_id`) REFERENCES `cp_user`(`user_id`),
  CONSTRAINT `fk_rs_news` FOREIGN KEY (`article_id`) REFERENCES `cp_news`(`article_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户已读状态';

-- 7. 种子：1 个 LOCAL admin 用户
INSERT INTO `cp_user`
  (`user_id`, `username`, `display_name`, `email`, `roles`, `status`, `provider`) VALUES
  ('00000000-0000-0000-0000-000000000001', 'admin', '系统管理员', 'admin@jinkoess.com',
   '["USER","ADMIN"]', 'ACTIVE', 'LOCAL');

-- ------------------------------------------------------------
-- 合并自 V6__supply_chain_collection_tasks.sql
-- ------------------------------------------------------------
-- ============================================================
-- V6 供应链看板 + 采集任务记录
-- 指标对象（indicator_points + series）+ 库存/贸易/供应商动态 + collection_tasks
-- 枚举码统一英文大写；时间统一UTC（展示层按用户时区转换）
-- ============================================================

-- 1. cp_indicator_series 指标序列元数据
CREATE TABLE `cp_indicator_series` (
  `code`         VARCHAR(64)   NOT NULL COMMENT '指标编码（唯一键）',
  `name`         VARCHAR(128)  NOT NULL COMMENT '指标显示名称',
  `unit`         VARCHAR(32)   NOT NULL COMMENT '单位',
  `data_scope`   VARCHAR(32)   NOT NULL DEFAULT 'EXTERNAL_MARKET_DATA' COMMENT 'EXTERNAL_MARKET_DATA/INTERNAL',
  `source_name`  VARCHAR(128)  NOT NULL COMMENT '数据来源名称',
  `latest_value` DECIMAL(16,4) NOT NULL COMMENT '最新值',
  `mom_change`   DECIMAL(8,2)  NOT NULL COMMENT '环比变化百分比',
  `created_at`   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`code`),
  KEY `idx_scope` (`data_scope`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='指标序列元数据';

-- 2. cp_indicator_point 指标时序数据点
CREATE TABLE `cp_indicator_point` (
  `id`          BIGINT        NOT NULL AUTO_INCREMENT,
  `series_code` VARCHAR(64)   NOT NULL COMMENT '关联指标编码',
  `point_date`  DATE          NOT NULL COMMENT '数据点日期',
  `value`       DECIMAL(16,4) NOT NULL COMMENT '数据点值',
  `created_at`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_series_date` (`series_code`, `point_date`),
  CONSTRAINT `fk_ip_series` FOREIGN KEY (`series_code`) REFERENCES `cp_indicator_series` (`code`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='指标时序数据点';

-- 3. cp_inventory_series 库存看板序列（组合图：柱状+折线）
CREATE TABLE `cp_inventory_series` (
  `id`          BIGINT        NOT NULL AUTO_INCREMENT,
  `name`        VARCHAR(128)  NOT NULL COMMENT '序列名称',
  `chart_type`  VARCHAR(16)   NOT NULL COMMENT '图表类型：bar/line',
  `unit`        VARCHAR(32)   NOT NULL COMMENT '单位',
  `data_scope`  VARCHAR(32)   NOT NULL DEFAULT 'EXTERNAL_MARKET_DATA' COMMENT 'EXTERNAL_MARKET_DATA/INTERNAL',
  `source_name` VARCHAR(128)  NOT NULL COMMENT '数据来源名称',
  `data`        JSON          NOT NULL COMMENT '数值数组',
  `months`      JSON          NOT NULL COMMENT '月份标签数组（多序列共享，按行冗余存储）',
  `sort_order`  INT           NOT NULL DEFAULT 0 COMMENT '展示排序',
  `created_at`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_order` (`sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='库存看板序列';

-- 4. cp_trade_record 贸易物流记录
CREATE TABLE `cp_trade_record` (
  `id`            VARCHAR(64)   NOT NULL COMMENT '提单号',
  `goods`         VARCHAR(512)  NOT NULL COMMENT '货物描述',
  `counterparty`  VARCHAR(128)  NOT NULL COMMENT '交易对手',
  `route`         VARCHAR(256)  NOT NULL COMMENT '航线',
  `trade_date`    DATE          NOT NULL COMMENT '提单日期',
  `status`        VARCHAR(32)   NOT NULL COMMENT '在途/已到港/清关中/已完成',
  `timeline`      JSON          NOT NULL COMMENT '时间线事件数组 [{time,event}]',
  `created_at`    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_status` (`status`),
  KEY `idx_date` (`trade_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='贸易物流记录';

-- 5. cp_supplier_update 供应商动态
CREATE TABLE `cp_supplier_update` (
  `id`           BIGINT        NOT NULL AUTO_INCREMENT,
  `supplier_name` VARCHAR(128) NOT NULL COMMENT '供应商名称',
  `update_type`  VARCHAR(64)   NOT NULL COMMENT '扩产/减产/停产/信用风险上升/信用风险下降/新品发布',
  `risk_level`   VARCHAR(16)   NOT NULL COMMENT 'high/medium/low',
  `update_date`  DATE          NOT NULL COMMENT '动态日期',
  `description`  TEXT          NOT NULL COMMENT '动态描述',
  `created_at`   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  `updated_at`   DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间UTC',
  PRIMARY KEY (`id`),
  KEY `idx_date` (`update_date`),
  KEY `idx_risk` (`risk_level`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应商动态';

-- 6. cp_collection_task 采集任务记录
CREATE TABLE `cp_collection_task` (
  `task_id`     VARCHAR(64)   NOT NULL COMMENT '采集任务ID',
  `source_id`   VARCHAR(32)   NOT NULL COMMENT '关联信源ID',
  `source_name` VARCHAR(128)  NOT NULL COMMENT '信源名称快照',
  `trigger_type` VARCHAR(16)  NOT NULL COMMENT 'MANUAL/SCHEDULED',
  `started_at`  DATETIME      NOT NULL COMMENT '开始时间UTC',
  `finished_at` DATETIME      NULL COMMENT '结束时间UTC',
  `fetched`     INT           NOT NULL DEFAULT 0 COMMENT '抓取条数',
  `published`   INT           NOT NULL DEFAULT 0 COMMENT '入库条数',
  `failed`      INT           NOT NULL DEFAULT 0 COMMENT '失败条数',
  `status`      VARCHAR(16)   NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS/PARTIAL/FAILED',
  `created_at`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`task_id`),
  KEY `idx_source` (`source_id`),
  KEY `idx_started` (`started_at`),
  CONSTRAINT `fk_ct_source` FOREIGN KEY (`source_id`) REFERENCES `cp_source` (`source_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采集任务记录';

-- ============================================================
-- 种子数据：指标序列元数据（6 条）
-- ============================================================
INSERT INTO `cp_indicator_series`
  (`code`, `name`, `unit`, `data_scope`, `source_name`, `latest_value`, `mom_change`) VALUES
  ('lic-lc', '电池级碳酸锂', '万元/吨', 'EXTERNAL_MARKET_DATA', 'SMM', 8.6200, 2.30),
  ('lfp-cathode', '磷酸铁锂正极材料', '万元/吨', 'EXTERNAL_MARKET_DATA', 'SMM', 4.0500, 1.10),
  ('electrolyte', '磷酸铁锂用电解液', '万元/吨', 'EXTERNAL_MARKET_DATA', 'SMM', 2.1800, -0.80),
  ('cu-foil', '6μm 锂电铜箔', '万元/吨', 'EXTERNAL_MARKET_DATA', 'SMM', 9.3500, 0.40),
  ('cell-price', '磷酸铁锂方形电芯（280Ah）', '元/Wh', 'EXTERNAL_MARKET_DATA', 'SMM', 0.3400, 0.90),
  ('jinko-procurement', '晶科 ESS 电芯采购成本指数', '指数', 'INTERNAL', '内部采购系统', 103.2000, 0.60);

-- ============================================================
-- 演示种子数据已按生产部署要求移除（2026-11-18）：
-- 原含 指标时序点（30 天模拟值）/ 库存看板序列（3 条）/ 贸易物流记录（4 条）/
--       供应商动态（5 条）/ 采集任务记录（5 条，与前端 mock 对齐）
-- 生产数据由采集链路与业务操作写入，表结构不受影响。
-- ============================================================

-- ------------------------------------------------------------
-- 合并自 V7__ai_log_news_id_nullable.sql
-- ------------------------------------------------------------
-- V7：智能问答（operation='qa'）无关联资讯，放开 ai_processing_log.news_id 非空限制
ALTER TABLE `ai_processing_log`
  MODIFY `news_id` CHAR(36) NULL COMMENT '资讯 article_id；qa 问答类调用为 NULL';

-- ------------------------------------------------------------
-- 合并自 V8__supply_chain_metric_model.sql
-- ------------------------------------------------------------
-- ============================================================
-- V8 供应链指标模型扩展（广期所仓单接入）
-- 指标口径：series 加 methodology_note/region；point 加 subject（多主体拆分预留）
-- 新增：cp_change_events 指标异动事件、cp_sc_collection_task 供应链采集任务记录
-- 说明：SMM/卓创等外部数据源不进信源体系（不建 cp_source 记录），仅用 source_name 快照
-- ============================================================

-- 1. 指标序列元数据：补口径说明与区域维度（技术设计文档 3.4）
ALTER TABLE `cp_indicator_series`
  ADD COLUMN `methodology_note` VARCHAR(300) NULL COMMENT '口径说明（采集渠道/统计规则）' AFTER `mom_change`,
  ADD COLUMN `region` VARCHAR(50) NULL COMMENT '适用区域（区域价格类指标用）' AFTER `methodology_note`;

-- 2. 指标数据点：subject 主体维度，唯一键放宽到 (series_code, point_date, subject)
--    现存 mock 数据 subject 以 ''（序列总量）落位，历史行为不变
ALTER TABLE `cp_indicator_point`
  ADD COLUMN `subject` VARCHAR(100) NOT NULL DEFAULT '' COMMENT '主体维度（仓库/品牌等），序列总量行为空串' AFTER `point_date`,
  DROP KEY `uk_series_date`,
  ADD UNIQUE KEY `uk_series_date_subject` (`series_code`, `point_date`, `subject`);

-- 3. 指标异动事件（技术设计文档 3.5：INDICATOR，OPEN→MERGED/DISMISSED 人工处置）
CREATE TABLE `cp_change_events` (
  `event_code`     VARCHAR(96)   NOT NULL COMMENT '事件编码（唯一键：指标:日期:类型）',
  `object_type`    VARCHAR(32)   NOT NULL COMMENT '对象类型：INDICATOR/NEWS/SUPPLIER',
  `object_id`      VARCHAR(64)   NOT NULL COMMENT '对象ID（指标编码等）',
  `change_type`    VARCHAR(32)   NOT NULL COMMENT '异动类型：WBILL_CHANGE/PRICE_CHANGE',
  `before_summary` VARCHAR(500)  NOT NULL DEFAULT '' COMMENT '异动前摘要',
  `after_summary`  VARCHAR(500)  NOT NULL DEFAULT '' COMMENT '异动后摘要（含明细归因）',
  `detected_at`    DATETIME      NOT NULL COMMENT '检出时间UTC',
  `severity`       VARCHAR(16)   NOT NULL DEFAULT 'LOW' COMMENT 'HIGH/MEDIUM/LOW（按变动幅度分档）',
  `status`         VARCHAR(16)   NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/MERGED/DISMISSED',
  `source_name`    VARCHAR(128)  NOT NULL DEFAULT '' COMMENT '数据来源名称快照（无外键）',
  `created_at`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`event_code`),
  KEY `idx_object` (`object_type`, `object_id`),
  KEY `idx_detected` (`detected_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='指标异动事件';

-- 4. 供应链采集任务记录（与资讯链路 cp_collection_task 分离：来源不走信源体系，无外键）
CREATE TABLE `cp_sc_collection_task` (
  `task_id`     VARCHAR(64)   NOT NULL COMMENT '采集任务ID（Python 侧生成）',
  `source_name` VARCHAR(128)  NOT NULL COMMENT '数据来源名称快照（如 广期所）',
  `trigger_type` VARCHAR(16)  NOT NULL COMMENT 'MANUAL/SCHEDULED',
  `started_at`  DATETIME      NOT NULL COMMENT '开始时间UTC',
  `finished_at` DATETIME      NULL COMMENT '结束时间UTC',
  `fetched`     INT           NOT NULL DEFAULT 0 COMMENT '抓取成功品种数',
  `saved`       INT           NOT NULL DEFAULT 0 COMMENT '入库成功指标数',
  `failed`      INT           NOT NULL DEFAULT 0 COMMENT '失败条数',
  `status`      VARCHAR(16)   NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS/PARTIAL/FAILED',
  `created_at`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间UTC',
  PRIMARY KEY (`task_id`),
  KEY `idx_started` (`started_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='供应链采集任务记录';

-- ------------------------------------------------------------
-- 合并自 V9__news_sources_batch12.sql
-- ------------------------------------------------------------
-- ============================================================
-- V9 新信源批次一/二：14 个储能资讯信源接入（cp_source 幂等种子）
-- 依据：2026-11-10 信源勘察结论（详见 services/ums-crawler-py/selectors/*.yaml 头部注释）
-- 口径：与 V1 种子对齐（region/language/category 参照既有种子）；
--       频率均 1/day；第一批新闻/政策类 P1，第二批低频监测型 P2
--       （监测型每日抓取列表页，Java 侧按规范化 URL 去重实现"有更新才入库"）
-- 幂等：INSERT ... ON DUPLICATE KEY UPDATE，重复执行不产生副作用
-- ============================================================

INSERT INTO `cp_source`
  (`source_id`, `source_name`, `region`, `source_type`, `entry_url`, `crawl_enabled`, `crawl_frequency`, `priority`, `language`, `category`, `crawl_status`, `remark`) VALUES
  -- ===== 第一批：新闻/政策，每日增量（P1）=====
  ('INT-04', 'ESS News', '全球', '储能行业媒体',
   'https://www.ess-news.com/category/markets/policy/', 1, '1/day', 'P1', 'en', '["BESS", "Policy"]', 'NotRun',
   'WordPress/pvmagazine 主题；robots Crawl-delay=10 已按 10s 限流；文章 /YYYY/MM/DD/slug/ 结构已联调（2026-11-10）'),
  ('INT-05', 'FERC', '海外/美国为主', '监管机构/政策发布',
   'https://www.ferc.gov/news-events/news/news-releases-headlines', 0, '1/day', 'P1', 'en', '["Policy", "Power Market"]', 'NotRun',
   '官网 WAF 拦截自动化请求（HTTP 403），须先修复访问（白名单/官方接口），不得对抗性绕过；选择器按 Drupal 标准结构预置，恢复后联调（2026-11-10）'),
  ('INT-06', 'ESG Today', '全球', 'ESG/储能行业媒体',
   'https://www.esgtoday.com/category/esg-news/', 1, '1/day', 'P1', 'en', '["BESS", "Policy"]', 'NotRun',
   'WordPress 架构静态可读，含储能/能源转型报道；robots 对 UMSBot 合规（2026-11-10）'),
  ('INT-07', 'DOE', '海外/美国为主', '政府机构/政策发布',
   'https://www.energy.gov/newsroom', 1, '1/day', 'P1', 'en', '["BESS", "Policy"]', 'NotRun',
   'Drupal 架构，文章 /articles/<slug>；正文 div.field--name-body，静态联调通过（2026-11-10）'),
  ('INT-08', 'Energy Trend', '全球/亚洲为主', '行业媒体/市场研究',
   'https://www.energytrend.com/news/', 1, '1/day', 'P1', 'en', '["BESS", "Power Market"]', 'NotRun',
   'TrendForce 旗下；多栏目 /news/ + /research/；robots 禁 /page/ 分页故单页抓取（2026-11-10）'),
  ('CN-03', '国际储能网', '中国', '行业媒体/政策聚合',
   'https://mchuneng.in-en.com/', 1, '1/day', 'P1', 'zh-CN', '["BESS", "Policy"]', 'NotRun',
   '移动端入口；栏目页在 chuneng.in-en.com（policy/ees/ees-cailiao/xiangmu）；标准 UA 超时改用浏览器 UA，站点偶发断连有重试（2026-11-10）'),
  ('CN-04', '时代储能网', '中国', '行业媒体',
   'https://eraes.com.cn/sy', 1, '1/day', 'P1', 'zh-CN', '["BESS", "Policy"]', 'NotRun',
   '全站 Vue SPA 需 Playwright（js_render）；栏目为动态路由，首页聚合各栏目最新内容单入口抓取；渲染等待约 10s（2026-11-10）'),
  ('CN-05', '数字储能网', '中国', '行业媒体',
   'https://www.desn.com.cn/index.html', 1, '1/day', 'P1', 'zh-CN', '["BESS", "Policy"]', 'NotRun',
   'SSL 证书过期（verify_ssl=false）；勘察时 https 返回 503 升级维护页、http 302 至 escn.com.cn（CN-01 已覆盖）；恢复后须复检选择器（2026-11-10）'),
  -- ===== 第二批：低频变更监测型，日抓列表 + Java 侧 URL 去重"有更新才入库"（P2）=====
  ('INT-09', '欧盟法规监测', '海外/欧洲为主', '政策聚合/官方监测',
   'https://european-union.europa.eu/news-and-events_en', 1, '1/day', 'P2', 'en', '["Policy", "BESS"]', 'NotRun',
   '监测型去重；条目跨域（ec.europa.eu/commission.europa.eu）已 normalize；presscorner 详情为 Angular SPA 需 Playwright（2026-11-10）'),
  ('CN-06', '阳光电源', '中国', '企业官网/厂商资讯',
   'https://www.sungrowpower.com/en/news-media-news-list', 1, '1/day', 'P2', 'en', '["BESS", "Power Market"]', 'NotRun',
   '监测型去重；中文站 /zh 不可达(404)，唯一可用入口为英文站故 language=en；Next.js SPA 需 Playwright（2026-11-10）'),
  ('CN-07', '海博思创', '中国', '企业官网/厂商资讯',
   'https://www.hyperstrong.com/news/company-news', 1, '1/day', 'P2', 'zh-CN', '["BESS", "Power Market"]', 'NotRun',
   '监测型去重；三栏目 company-news/exhibition-events/industry-insights；列表与详情均 JS 渲染 js_render（2026-11-10）'),
  ('CN-08', 'CATL', '中国', '企业官网/厂商资讯',
   'https://www.catl.com/news/', 1, '1/day', 'P2', 'zh-CN', '["BESS", "Power Market"]', 'NotRun',
   '监测型去重；静态列表 /news/NNNNN.html；robots.txt 为 200 空 404 页按允许处理（2026-11-10）'),
  ('CN-09', 'CNAS', '中国', '认证机构/标准动态',
   'https://www.cnas.org.cn/', 1, '1/day', 'P2', 'zh-CN', '["Policy", "BESS"]', 'NotRun',
   '监测型去重；通知公告/认可公告栏目列表 JS 装载，采用首页静态聚合块抓取 /zxzx/*/art/ 文章（2026-11-10）'),
  ('CN-10', 'SAMR标准平台', '中国', '标准平台/官方监测',
   'https://std.samr.gov.cn/gb/gbOpinion', 1, '1/day', 'P2', 'zh-CN', '["Policy", "BESS"]', 'NotRun',
   '监测型去重；国家标准列表为纯 JS 应用（gbQueryPage XHR），js_render 渲染表格行；详情 gbDetailed?id 链接（2026-11-10）')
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

-- ------------------------------------------------------------
-- 合并自 V10__news_sources_batch3.sql
-- ------------------------------------------------------------
-- ============================================================
-- V10 新信源批次三：10 个海外低频监测信源接入（cp_source 幂等种子）
-- 依据：2026-11-12 信源勘察结论（详见 services/ums-crawler-py/selectors/int_1*.yaml 头部注释）
-- 口径：与 V9 批次二对齐（监测型 P2，日抓列表页 + Java 侧规范化 URL 去重"有更新才入库"）
-- 说明：M#7 ESN Premium（同站 premium 栏目）因 Cloudflare 挑战未接入，待条件成熟
-- 幂等：INSERT ... ON DUPLICATE KEY UPDATE，重复执行不产生副作用
-- ============================================================

INSERT INTO `cp_source`
  (`source_id`, `source_name`, `region`, `source_type`, `entry_url`, `crawl_enabled`, `crawl_frequency`, `priority`, `language`, `category`, `crawl_status`, `remark`) VALUES
  ('INT-10', 'Ember', '全球', '能源转型数据/研究机构',
   'https://ember-energy.org/latest-insights/', 1, '1/day', 'P2', 'en', '["BESS", "Power Market"]', 'NotRun',
   '监测型去重；Cloudflare 挑战拦截 httpx，js_render 渲染；洞察/数据集发布列表（2026-11-12）'),
  ('INT-11', 'IRENA', '全球', '国际组织/数据出版物',
   'https://www.irena.org/Data', 1, '1/day', 'P2', 'en', '["BESS", "Power Market"]', 'NotRun',
   '监测型去重；Azure WAF + SPA 拦截 httpx，js_render 渲染；能源转型展望/统计数据页（2026-11-12）'),
  ('INT-12', 'IEA', '全球', '国际组织/数据出版物',
   'https://www.iea.org/news', 1, '1/day', 'P2', 'en', '["BESS", "Power Market"]', 'NotRun',
   '监测型去重；article 列表 SSR 可读，news 单入口（/reports 为按钮云无日期不兼容未混抓）；分页 ?page=N；UA UMSBot 可用（2026-11-12）'),
  ('INT-13', 'SolarPower Europe', '全球/欧洲为主', '行业协会/报告出版物',
   'https://www.solarpowereurope.org/news', 1, '1/day', 'P2', 'en', '["BESS", "Power Market"]', 'NotRun',
   '监测型去重；Nuxt SPA，/insights* 均 404 唯一可用入口为 /news；js_render 9s，div.publication 列表，分页参数站点忽略仅单页；press-release 详情部分无日期元素（2026-11-12）'),
  ('INT-14', 'Nord Pool', '海外/欧洲为主', '电力交易所/市场数据',
   'https://www.nordpoolgroup.com/en/', 1, '1/day', 'P2', 'en', '["Power Market", "BESS"]', 'NotRun',
   '监测型去重；Episerver+Alpine.js，新闻列表 XHR 注入，js_render 12s 抓首页 Latest news 区块（li.message）；白皮书非列表页；站点有新闻稿 RSS 可后续切 XML（2026-11-12）'),
  ('INT-15', 'AEMO', '海外/澳大利亚', '电力市场运营/报告出版物',
   'https://www.aemo.com.au/library/major-publications', 0, '1/day', 'P2', 'en', '["Power Market", "BESS"]', 'NotRun',
   '监测型去重；Cloudflare 挑战拦截 httpx（INT-10 同款，连 Playwright 无头也无法过指纹校验，需参考 Wayback 存档方案）；探测未完成 yaml 未产出，联调后启用（2026-11-12）'),
  ('INT-16', 'ACERA', '海外/智利', '行业协会/报告出版物',
   'https://www.acera.cl/noticias/', 1, '1/day', 'P2', 'es', '["Power Market", "BESS"]', 'NotRun',
   '监测型去重；智利新能源协会，WordPress SSR /noticias/（/centro-de-informacion 为导航聚合页）；西语列表日期 dateparser 不识别，详情页 ISO time 兜底（2026-11-12）'),
  ('INT-17', 'Energy Storage Europe', '海外/欧洲为主', '行业协会/报告出版物',
   'https://energystorageeurope.eu/publications/activity-reports/', 1, '1/day', 'P2', 'en', '["BESS", "Policy"]', 'NotRun',
   '监测型去重；静态站，activity-reports/policy-papers/reports-and-studies/current-news 多栏目（2026-11-12）'),
  ('INT-18', 'Baringa', '全球', '咨询机构/洞察出版物',
   'https://www.baringa.com/en/insights/', 1, '1/day', 'P2', 'en', '["BESS", "Power Market"]', 'NotRun',
   '监测型去重；Vue SPA 列表客户端渲染 js_render 9s（div.listing__results>div.card×12/页，无 URL 分页）；日期 meta article:published_time；正文 div.rich-text__inner（2026-11-12）'),
  ('INT-19', 'Renewables Now', '全球', '行业媒体',
   'https://renewablesnow.com/news/energy-storage/', 1, '1/day', 'P2', 'en', '["BESS", "Power Market"]', 'NotRun',
   '监测型去重；P#4/M#11 双方信源；2026-11-12 复测 403 已解除；屏 UMSBot 需 Chrome UA；储能板块 24 条/页；页内有响应式双份渲染，页内重复由 Java 端 original_url 去重兜底；详情页订阅墙不绕过（2026-11-12）')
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

-- ------------------------------------------------------------
-- 合并自 V11__news_sources_batch4.sql
-- ------------------------------------------------------------
-- ============================================================
-- V11 新信源批次四：2026-11-17 六信源接入/停用处置（cp_source 幂等种子）
-- 依据：2026-11-17 信源复测结论（详见 services/ums-crawler-py/selectors/int_0*.yaml 头部注释
--       与 储能资讯平台信源抓取问题清单_v1.0.md）
-- 覆盖：INT-01（curl 传输方案联调通过，启用）、INT-03（inline 摘要模式联调通过，启用）、
--       INT-15（Wayback yaml 已产出，通道待联调）、M-07（Cloudflare 挑战，条件接入）、
--       CN-05（站点停运，置 0）、INT-05（IP 级屏蔽复测，维持停用）
-- 幂等：INSERT ... ON DUPLICATE KEY UPDATE，重复执行不产生副作用
-- ============================================================

INSERT INTO `cp_source`
  (`source_id`, `source_name`, `region`, `source_type`, `entry_url`, `crawl_enabled`, `crawl_frequency`, `priority`, `language`, `category`, `crawl_status`, `remark`) VALUES
  ('INT-01', 'Utility Dive', '海外/美国为主', '能源行业媒体',
   'https://www.utilitydive.com/topic/storage/', 1, '1/day', 'P0', 'en', '["BESS", "Power Market"]', 'NotRun',
   'fetch_transport:curl 方案联调通过（2026-11-17）：WAF 按 TLS 指纹拦 httpx/无头浏览器，系统 curl 直连 200；列表 26 条全 /news/，详情 h1.display-heading-04 + div.article-body + JSON-LD datePublished 兜底；黄金样本回归测试通过'),
  ('INT-03', 'eszoneo', '全球/欧洲为主', '储能政策情报',
   'https://eszoneo.com/intel/policy-updates', 1, '1/day', 'P0', 'en', '["BESS", "Policy"]', 'NotRun',
   'inline 摘要模式联调通过（2026-11-17）：Playwright 渲染 15 条卡片，卡片无公开详情页（view more 为登录弹窗），未登录仅摘要级条目——list 卡片即条目不发详情请求；全文获取需账号，非对抗不绕登录'),
  ('INT-15', 'AEMO', '海外/澳大利亚', '电力市场运营/报告出版物',
   'https://web.archive.org/web/20991231/https://www.aemo.com.au/library/major-publications', 0, '1/day', 'P2', 'en', '["Power Market", "BESS"]', 'NotRun',
   'yaml 已产出（2026-11-17）：全域名 IP 级 403（httpx/curl/Playwright 均拒），参考 INT-10 走 Wayback 存档方案；本网络 web.archive.org 被墙无法联调，选择器为预置占位，海外出口可用后冒烟修订再启用'),
  ('M-07', 'ESN Premium', '全球', '储能行业媒体/订阅栏目',
   'https://www.energy-storage.news/premium/', 0, '1/day', 'P1', 'en', '["BESS", "Power Market"]', 'NotRun',
   '条件接入（2026-11-17）：/premium/ 复测 403 Cloudflare Just a moment 挑战（免费主站 INT-02 正常）；同站异库本栏目不强行绕过；启用条件：账号订阅+IP 白名单或 Cloudflare 放行，届时复用 INT-02 选择器'),
  ('CN-05', '数字储能网', '中国', '行业媒体',
   'https://www.desn.com.cn/index.html', 0, '1/day', 'P1', 'zh-CN', '["BESS", "Policy"]', 'NotRun',
   '确认停用（2026-11-17 复检）：https 仍 503 升级维护占位页，http 302 至 escn.com.cn（CN-01 已覆盖该内容源）；yaml 保留供站点恢复后复检'),
  ('INT-05', 'FERC', '海外/美国为主', '监管机构/政策发布',
   'https://www.ferc.gov/news-events/news/news-releases-headlines', 0, '1/day', 'P1', 'en', '["Policy", "Power Market"]', 'NotRun',
   'IP 级屏蔽复测（2026-11-17）：全域名含 elibrary/RSS/API 一律 Cloudflare 403 Attention Required，curl 与 Playwright 同拒，非对抗原则下本网络无可用通道；启用条件：海外出口或白名单，恢复后按 Drupal 预置选择器联调')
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

-- ------------------------------------------------------------
-- 合并自 V12__ai_analysis_v2_structure.sql
-- ------------------------------------------------------------
-- V12: AI 分析结构升级（资讯中心 v2 形态）
-- cp_news_analysis 新增 region/dimension/core_views/impact/opportunity 列（AI v2 策略输出）
-- 旧列（policy_status/policy_name/issuing_authority/effective_date/bess_relevance/jinko_ess_relevance）保留不删，
-- 历史数据不迁移；importance_score 沿用 TINYINT UNSIGNED，评分口径由 1-10 调整为 0-100。

ALTER TABLE `cp_news_analysis`
  ADD COLUMN `region`      VARCHAR(16) NULL COMMENT '区域（AI v2）：中东/拉美/北美/欧洲/中国/亚太' AFTER `news_id`,
  ADD COLUMN `dimension`  VARCHAR(32) NULL COMMENT '分析维度（AI v2）：政策与合规/市场规模与趋势/行业与竞品/项目与机会' AFTER `region`,
  ADD COLUMN `core_views` TEXT         NULL COMMENT '核心观点（JSON 字符串数组，2-4 条）' AFTER `dimension`,
  ADD COLUMN `impact`     TEXT         NULL COMMENT '影响判断（AI v2）' AFTER `core_views`,
  ADD COLUMN `opportunity` TEXT       NULL COMMENT '潜在机会（AI v2）' AFTER `impact`;

-- ------------------------------------------------------------
-- 合并自 V13__news_sources_batch5.sql
-- ------------------------------------------------------------
-- ============================================================
-- V13 信源批次五：2026-11-18 未完成清单序号 1/2/3/5/12 处置（cp_source 幂等种子）
-- 依据：2026-11-18 复测结论（详见 services/ums-crawler-py/selectors/*.yaml 头部注释
--       与 未完成信源清单_v1.0.xlsx）
-- 覆盖：P-20（SPE /publications 当日恢复可达，Playwright 冒烟 20 条 + 两类详情验证，
--       新建 yaml + 黄金样本，启用）、INT-03（复测通过：15 条 themes_intel 卡片正常，
--       vcode 为常驻挂件非采集墙，维持启用）、INT-05（复测仍 IP 级 403，维持停用）、
--       INT-15（aemo 403 + web.archive.org 仍被墙，维持停用）、
--       M-07（premium 复测仍 Cloudflare 挑战，yaml 预置落地，条件接入）
-- 幂等：INSERT ... ON DUPLICATE KEY UPDATE，重复执行不产生副作用
-- ============================================================

INSERT INTO `cp_source`
  (`source_id`, `source_name`, `region`, `source_type`, `entry_url`, `crawl_enabled`, `crawl_frequency`, `priority`, `language`, `category`, `crawl_status`, `remark`) VALUES
  ('P-20', 'SolarPower Europe 报告出版物', '海外/欧洲', '行业协会/研究报告',
   'https://www.solarpowereurope.org/publications', 1, '1/day', 'P2', 'en', '["BESS", "Policy", "Solar"]', 'NotRun',
   '联调通过（2026-11-18）：/publications 当日恢复可达（11-12 时为 JS 注入无稳定结构）；Nuxt SPA js_render 9s，div.publication 单页 20 条含类型标签；详情三类链接（/advocacy/policy-letters、/advocacy/position-papers、/insights/thematic-reports）均 SSR 公开可达，h1 + c-text-full-width__content + specialTitle__subtitle 日期实测命中；公开 PDF 下载才需表单/会员，详情采集无碍；黄金样本 P-20_list/detail.html 回归测试通过')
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

-- INT-03 复测通过：维持启用，更新记录
UPDATE `cp_source` SET `remark` =
  '复测通过（2026-11-18）：渲染 15 条 themes_intel 卡片正常，inline 摘要模式持续有效；页面 DOM 常驻 vcode/register 组件但未拦截未登录访客列表渲染（非采集墙）；此前 2026-11-17 联调结论维持：卡片无公开详情页，全文需账号不绕登录'
WHERE `source_id` = 'INT-03';

-- INT-05 复测仍 IP 级 403：维持停用，更新记录
UPDATE `cp_source` SET `remark` =
  'IP 级屏蔽复测（2026-11-17 / 2026-11-18）：全域名含 elibrary/RSS/API 一律 Cloudflare 403 Attention Required，curl 与 Playwright 同拒，非对抗原则下本网络无可用通道；启用条件：海外出口或白名单，恢复后按 Drupal 预置选择器联调'
WHERE `source_id` = 'INT-05';

-- INT-15 复测：aemo 仍 403，web.archive.org 仍被墙：维持停用，更新记录
UPDATE `cp_source` SET `remark` =
  'yaml 已产出（2026-11-17）：aemo.com.au 全域名 IP 级 403，参考 INT-10 走 Wayback 存档方案；2026-11-18 复测 web.archive.org（http/https + archive.org API）均 TCP 超时被墙，无法联调，选择器维持预置占位；海外出口可用后冒烟修订再启用'
WHERE `source_id` = 'INT-15';

-- M-07 复测仍 Cloudflare 挑战：yaml 预置落地，条件接入
UPDATE `cp_source` SET `remark` =
  '条件接入（2026-11-17 / 2026-11-18 复测）：/premium/ 均为 Cloudflare Just a moment 挑战 403（免费主站 INT-02 正常）；同站异库不强行绕过；选择器 yaml 已预置（m_07_esn_premium.yaml，复用 INT-02 WordPress 结构）；启用条件：账号订阅+IP 白名单或 Cloudflare 放行'
WHERE `source_id` = 'M-07';

-- ------------------------------------------------------------
-- 合并自 V14__user_department_columns.sql
-- ------------------------------------------------------------
-- ============================================================
-- V14 cp_user 增加部门字段（IAM 组织同步 IAM4_Org_getOrg_JWT 按需补全）
-- 背景：登录（SSO/IAM userinfo）若未携带部门 id（ORG_SN），登录链路调用
--       IAM 组织同步接口按部门名称查询补全；推送晶彩卡片时按部门分组
--       （市场部 / 产品部 / 供应链）定向推送。
-- department      部门编码（IAM ORG_SN，如 00211717）
-- department_name 部门名称（IAM ORG_NAME，如 "市场部"）
-- ============================================================

ALTER TABLE `cp_user`
    ADD COLUMN `department` VARCHAR(64) NULL COMMENT '部门编码（IAM ORG_SN，登录时按需经组织同步接口补全）' AFTER `provider`,
    ADD COLUMN `department_name` VARCHAR(128) NULL COMMENT '部门名称（IAM ORG_NAME）' AFTER `department`;
