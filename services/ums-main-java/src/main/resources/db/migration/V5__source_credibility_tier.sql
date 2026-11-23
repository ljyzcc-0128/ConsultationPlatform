-- 信源可信度排级（人工维护）：为"同事件多来源时按排级选择跳转信源"预留口子
-- 1=最高（官方/一手权威） / 2=常规（主流行业媒体，默认） / 3=低（转述/聚合类）
ALTER TABLE `cp_source`
    ADD COLUMN `credibility_tier` TINYINT NOT NULL DEFAULT 2
        COMMENT '信源可信度排级（人工维护）：1=最高/2=常规/3=低；事件情报存在多条来源资讯时，按此排级选择跳转目标' AFTER `priority`;
