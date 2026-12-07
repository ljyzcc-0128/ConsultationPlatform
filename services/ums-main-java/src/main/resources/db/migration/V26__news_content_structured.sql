-- 补全 §8.3.2 契约扩展：raw.item.fetched.item 的 tables/attachments 作为独立结构化字段入库。
-- 落库形态选择 JSON 列（与 cp_news_analysis.issuing_authority 的 JSON 用法一致），
-- 与正文同表（cp_news_content 1:1），无需新表与联表；无结构化数据时为 NULL。
ALTER TABLE `cp_news_content`
  ADD COLUMN `tables` JSON NULL
    COMMENT '详情页表格结构化：[{headers:[...], rows:[[...]]}]；无则NULL' AFTER `body`,
  ADD COLUMN `attachments` JSON NULL
    COMMENT '详情页附件结构化：[{name, url, ext, text}]；无则NULL' AFTER `tables`;
