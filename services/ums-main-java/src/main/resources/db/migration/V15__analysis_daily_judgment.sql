-- 每日维度研判升级：从"总结"到"判断+建议"
-- judgment：态势判断（方向性结论：如 机会扩大/短期承压/转折信号 + 一句依据）
-- actions：行动建议（JSON 字符串数组，3-4 条可执行的下一步动作与方向）
ALTER TABLE cp_analysis_daily
    ADD COLUMN judgment VARCHAR(400) NULL COMMENT '态势判断（方向性结论+依据，AI 生成）' AFTER focus_items,
    ADD COLUMN actions  TEXT        NULL COMMENT '行动建议（JSON 数组，3-4 条下一步动作与方向）' AFTER judgment;
