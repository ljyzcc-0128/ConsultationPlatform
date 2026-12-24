-- ============================================================
-- V39：关注企业别名补齐（支撑 AI 事件抽取消歧，competitorEventExtractJob
-- 的 watchlist 命中依赖 name + aliases）。
-- 来源：业务《各区域竞品动态跟踪.xlsx》名单中的品牌写法 + 常见英文/中文变体。
--
-- 重复企业合并：名单中 Goodwe 与 固德威、SAJ 与 三晶 为同一企业
-- （V38 按名单原文插成了两条），此处并入主档后删除重复行。
-- 现有主档 aliases 可能已有抽取管道自动学习的内容（V35 回写），
-- 用 JSON_MERGE_PRESERVE 追加（个别重复项无害，仅作命中提示）。
-- ============================================================

-- 1. 重复企业事件转移到主档（防御性：刚并入的企业尚无事件，正常为 0 行）
UPDATE cp_competitor_event e
JOIN cp_competitor dup ON dup.name = 'Goodwe'
JOIN cp_competitor main ON main.name = '固德威'
SET e.competitor_id = main.id
WHERE e.competitor_id = dup.id;

UPDATE cp_competitor_event e
JOIN cp_competitor dup ON dup.name = 'SAJ'
JOIN cp_competitor main ON main.name = '三晶'
SET e.competitor_id = main.id
WHERE e.competitor_id = dup.id;

DELETE FROM cp_competitor WHERE name IN ('Goodwe', 'SAJ');

-- 2. 现有 5 家主档：追加名单写法（保留管道已学习的别名）
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('CATL', '宁德', '宁德时代新能源')) WHERE name = '宁德时代';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Sungrow', '阳光', 'Sungrow Power')) WHERE name = '阳光电源';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('BYD', '弗迪电池')) WHERE name = '比亚迪';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('TESLA', 'Tesla', 'Tesla Energy')) WHERE name = '特斯拉';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Sigen', '思格', 'SigenStor')) WHERE name = '思格新能源';

-- 3. V38 并入的名单企业：补齐中英文别名（无可靠变体的企业不设置，保持 NULL）
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('伊顿')) WHERE name = 'Eaton';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('派能科技', 'Pytes')) WHERE name = '派能';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('正泰电源', 'Chint Power')) WHERE name = 'CPS';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('东方日升', 'Risen Energy')) WHERE name = 'Risen';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Ginlong', '锦浪科技', 'Solis')) WHERE name = '锦浪';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Deye', '德业股份')) WHERE name = '德业';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Growatt', '古瑞瓦特新能源')) WHERE name = '古瑞瓦特';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Hoymiles', '禾迈股份')) WHERE name = '禾迈';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Goodwe', 'GoodWe Technologies')) WHERE name = '固德威';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Huawei', '华为数字能源')) WHERE name = '华为';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Gotion', '国轩高科')) WHERE name = '国轩';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('JA Solar', '晶澳科技')) WHERE name = '晶澳';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('LONGi', '隆基绿能', '隆基乐叶')) WHERE name = '隆基';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('SAJ', '三晶电气')) WHERE name = '三晶';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Hithium', '海辰储能')) WHERE name = '海辰';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Trina', 'Trina Storage', '天合储能')) WHERE name = '天合';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Sunwoda', '欣旺达动力')) WHERE name = '欣旺达';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('LG', 'LGES', 'LG新能源', 'LG Energy')) WHERE name = 'LG Energy Solution';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('松下')) WHERE name = 'Panasonic';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('SolaX Power', '艾罗能源')) WHERE name = 'SolaX';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Fox ESS')) WHERE name = 'FOX';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('奇点能源')) WHERE name = '奇点';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Kstar', '科士达股份')) WHERE name = '科士达';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Fluence', 'Fluence Energy')) WHERE name = 'FLUENCE';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Wärtsilä', 'Wartsila')) WHERE name = 'Wartsila 瓦锡兰';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('特变电工', 'TBEA')) WHERE name = '特变';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('赣锋锂业', 'Ganfeng')) WHERE name = '赣锋';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('科陆电子', 'CLOU')) WHERE name = '科陆';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('运达股份', 'Windey')) WHERE name = '运达';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('CRRC', '中车株洲所')) WHERE name = '中车';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Envision', '远景能源', 'Envision Energy')) WHERE name = '远景';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('上能电气', 'Sineng')) WHERE name = '上能';
UPDATE cp_competitor SET aliases = JSON_MERGE_PRESERVE(COALESCE(aliases, JSON_ARRAY()), JSON_ARRAY('Hyperstrong')) WHERE name = '海博思创';

-- ============================================================
-- 说明：BSLBATT、新能安、Gulf Energy、Elecnova、沃泰 暂无可靠别名变体，
-- 保持 NULL（抽取仅按主档名命中），后续可在管理关注企业中手工补充。
-- ============================================================
