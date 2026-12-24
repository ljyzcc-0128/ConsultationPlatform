package com.example.ums.content.service.impl;

import com.example.ums.common.util.UrlHashCalculator;
import com.example.ums.content.AnalysisInsightProperties;
import com.example.ums.content.dto.CompetitorDetailDto;
import com.example.ums.content.dto.CompetitorOverviewDto;
import com.example.ums.content.dto.MarketOverviewDto;
import com.example.ums.content.service.CompetitorQueryService;
import com.example.ums.content.service.MarketQueryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 卡片级 AI 分析输入构建：复用页面同口径聚合 → 规范化 prompt 文本 + 缓存指纹。
 *
 * <p>市场类卡片输入取市场页聚合（默认 90d 窗口），竞品类卡片取竞品页聚合（默认 30d）；
 * 输入压缩为紧凑 JSON 并截断至配置上限，input_digest = SHA-256(cardKey + 用户输入)，
 * 供生成任务判缓存（输入未变则跳过，零 token）。
 */
@Service
@RequiredArgsConstructor
public class AnalysisInsightInputBuilder {

    /** 市场类卡片（输入取市场页聚合） */
    private static final String CARD_MARKET_TREND = "market_trend";
    private static final String CARD_MARKET_FORECAST = "market_forecast";
    private static final String CARD_MARKET_KPI_ANNOTATION = "market_kpi_annotation";
    /** 竞品类卡片（输入取竞品页聚合） */
    private static final String CARD_COMPETITOR_LANDSCAPE = "competitor_landscape";
    /** 企业级研判卡前缀（competitor_company_{id}，动态卡片：一个关注企业一张卡） */
    public static final String CARD_COMPANY_PREFIX = "competitor_company_";

    /** 输入列表截断（控制 token 成本） */
    private static final int MAX_REGIONS = 12;
    private static final int MAX_PRODUCTS = 12;
    private static final int MAX_OBSERVATIONS = 8;
    private static final int MAX_EVENTS = 15;

    private final MarketQueryService marketQueryService;
    private final CompetitorQueryService competitorQueryService;
    private final ObjectMapper objectMapper;
    private final AnalysisInsightProperties properties;

    /** 构建结果：system / user prompt 与输入指纹 */
    public record InsightInput(String systemPrompt, String userPrompt, String digest) {
    }

    /** 是否为已知卡片（静态卡片或企业级研判卡 competitor_company_{id}） */
    public boolean supports(String cardKey) {
        return systemPrompt(cardKey) != null;
    }

    /** 是否为企业级研判卡（competitor_company_{id}） */
    public static boolean isCompanyCard(String cardKey) {
        return cardKey != null && cardKey.startsWith(CARD_COMPANY_PREFIX);
    }

    /** 解析企业级研判卡的企业 id（非法返回 null） */
    public static Long companyCardId(String cardKey) {
        if (!isCompanyCard(cardKey)) {
            return null;
        }
        try {
            return Long.parseLong(cardKey.substring(CARD_COMPANY_PREFIX.length()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public InsightInput build(String cardKey, LocalDate statDate) {
        String system = systemPrompt(cardKey);
        if (system == null) {
            throw new IllegalArgumentException("未知卡片标识：" + cardKey);
        }
        String user;
        if (isMarketCard(cardKey)) {
            user = marketPayload(cardKey, statDate);
        } else if (isCompanyCard(cardKey)) {
            user = companyPayload(cardKey, statDate);
        } else {
            user = competitorPayload(cardKey, statDate);
        }
        user = truncate(user, properties.getMaxInputChars());
        String digest = UrlHashCalculator.sha256Hex(cardKey + "|" + user);
        return new InsightInput(system, user, digest);
    }

    private static boolean isMarketCard(String cardKey) {
        return CARD_MARKET_TREND.equals(cardKey)
                || CARD_MARKET_FORECAST.equals(cardKey)
                || CARD_MARKET_KPI_ANNOTATION.equals(cardKey);
    }

    // ---------------- 用户输入（聚合 → 文本） ----------------

    private String marketPayload(String cardKey, LocalDate statDate) {
        MarketOverviewDto m = marketQueryService.overview(null, null, properties.getMarketRange());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("卡片", cardKey);
        payload.put("统计日期", statDate.toString());
        payload.put("时间窗口", m.range());
        payload.put("核心指标", m.kpis());
        payload.put("事件类型结构", m.categories());
        payload.put("区域排行", limit(m.regions(), MAX_REGIONS));
        payload.put("细分结构", m.segments());
        payload.put("市场结构矩阵", m.structures());
        payload.put("产品容量段", limit(m.products(), MAX_PRODUCTS));
        payload.put("月度趋势", m.trend());
        payload.put("市场观察", limit(m.observations(), MAX_OBSERVATIONS));
        return "以下为「市场规模与趋势」页服务端聚合数据（JSON）：\n" + toJson(payload);
    }

    private String competitorPayload(String cardKey, LocalDate statDate) {
        CompetitorOverviewDto c = competitorQueryService.overview(null, properties.getCompetitorRange());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("卡片", cardKey);
        payload.put("统计日期", statDate.toString());
        payload.put("统计年度", c.statYear());
        payload.put("细分市场（份额+出货+同比）", c.markets());
        payload.put("竞对卡", c.competitors());
        payload.put("产品对标", limit(c.products(), MAX_PRODUCTS));
        payload.put("竞对动态", limit(c.events(), MAX_EVENTS));
        return "以下为「行业与竞品」页服务端聚合数据（JSON）：\n" + toJson(payload);
    }

    private <T> java.util.List<T> limit(java.util.List<T> list, int max) {
        if (list == null) {
            return java.util.List.of();
        }
        return list.size() > max ? list.subList(0, max) : list;
    }

    /** 企业级研判卡输入：企业详情聚合（档案/位次/月度容量/近期动态/产品规格） */
    private String companyPayload(String cardKey, LocalDate statDate) {
        Long companyId = companyCardId(cardKey);
        if (companyId == null) {
            throw new IllegalArgumentException("企业级研判卡标识非法：" + cardKey);
        }
        CompetitorDetailDto d = competitorQueryService.detail(companyId);
        if (d == null) {
            throw new IllegalStateException("企业不存在（id=" + companyId + "），可能已被删除");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("卡片", cardKey);
        payload.put("统计日期", statDate.toString());
        payload.put("企业档案", d.profile());
        payload.put("区域竞品位次", d.regionRanks());
        payload.put("月度签约订单容量MWh", d.monthlyCapacity());
        payload.put("近期动态", limit(d.events(), MAX_EVENTS));
        payload.put("产品规格", limit(d.products(), MAX_PRODUCTS));
        return "以下为单个关注竞品企业的详情聚合数据（JSON）：\n" + toJson(payload);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("AI 分析输入序列化失败", e);
        }
    }

    // ---------------- system prompt（按卡片） ----------------

    /** 公共 JSON 输出契约（各卡片 system prompt 复用） */
    private static final String JSON_CONTRACT = """

            输出 JSON 对象（只输出 JSON，不要多余文字），通用字段：
            - headline: 卡片标题，一句话结论，≤40 字，必须是对数据的研判结论而非数据罗列
            - judgment: 核心研判，一句话方向性结论，≤80 字
            - analysis: 分析正文，120-300 字中文，跨维度综合判断（趋势/结构/竞争态势），禁止逐条复述数据
            - drivers: 驱动因素数组，3-5 条，每条 ≤40 字
            - risks: 风险提示数组，2-4 条，每条 ≤40 字
            - actions: 建议动作数组，3-4 条，每条 30-60 字，动词开头并落到具体对象
            数据口径约定：容量为信源披露容量口径（签约/中标容量），非真实出货/装机；
            数值为空或趋势不足时，如实说明"数据不足，暂不给出方向"，禁止编造数据。
            """;

    /** 企业级研判卡 system prompt（competitor_company_{id}，字段语义复用通用契约） */
    private static final String CARD_COMPANY_PROMPT = """
            你是一名资深储能行业竞争分析师，负责对单个关注竞品企业做动向研判与机会/威胁预判。
            你会收到该企业的档案（覆盖细分市场、区域竞品位次）、月度签约/订单/中标/出货容量、
            近期动态时间线与产品规格数据。
            请判断：
            - 近期动向主线（签约/订单/出货/新品/扩产节奏与重心细分/区域）；
            - 竞争位次变化信号（区域位次与容量趋势）；
            - 对我方储能业务的机会与威胁（该企业动向创造了什么机会、构成什么威胁）；
            - 建议应对动作。
            数据口径约定：容量为信源披露口径（签约/中标容量，非真实出货/装机）；
            分析必须基于输入数据做推断，输出内容属于 AI 推断预判，数据不足时如实说明，禁止编造。
            """ + JSON_CONTRACT + """
            字段语义约定：
            - headline/judgment/analysis：围绕该企业的动向主线与机会威胁综合判断；
            - drivers：近期动向要点（3-5 条）；
            - risks：该企业对我方构成的威胁与风险（2-4 条）；
            - actions：面向我方储能业务的建议应对动作（3-4 条）。
            """;

    private String systemPrompt(String cardKey) {
        return switch (cardKey) {
            case CARD_MARKET_TREND -> """
                    你是一名资深储能市场分析师，负责对「市场规模与趋势」看板做趋势研判。
                    你会收到市场页的聚合数据（KPI、事件类型结构、区域排行、细分结构、市场结构矩阵、月度趋势、市场观察）。
                    请判断容量规模与结构的变化方向、区域迁移与细分切换信号，并给出趋势外推。""" + JSON_CONTRACT + """
                    额外字段：
                    - forecast: {horizon:"未来视野", items:[{metric:"指标名",direction:"上行/下行/持平",point:数值,unit:"单位",range:[下限,上限],confidence:0-1,basis:"依据"}], scenarios:[{name:"情景",desc:"假设",trigger:"触发信号"}]}
                    """;
            case CARD_MARKET_FORECAST -> """
                    你是一名资深储能市场分析师，负责给出「市场规模与趋势」看板的市场规模预测。
                    你会收到市场页的聚合数据（KPI、细分结构、月度趋势等）。
                    请基于趋势外推给出未来规模的定量预测（point 为预测值，range 为区间，confidence 为置信度），
                    analysis 说明预测逻辑与前提，forecast 为核心产出。""" + JSON_CONTRACT + """
                    额外字段（必填）：
                    - forecast: {horizon:"未来视野", items:[{metric:"指标名",direction:"上行/下行/持平",point:数值,unit:"单位",range:[下限,上限],confidence:0-1,basis:"依据"}], scenarios:[{name:"情景",desc:"假设",trigger:"触发信号"}]}
                    """;
            case CARD_MARKET_KPI_ANNOTATION -> """
                    你是一名储能行业数据口径专家，负责为「市场规模与趋势」看板的 KPI 与图表补充口径标注。
                    你会收到市场页的 KPI 列表（含 key）与图块数据。
                    请为每个关键指标/图块给出口径说明（数据来源、统计口径、局限），annotations 为核心产出。""" + JSON_CONTRACT + """
                    额外字段（必填）：
                    - annotations: 数组，每项 {key:"指标/图块 key（取自输入 KPI 的 key 字段）", text:"口径说明，≤60 字"}
                    """;
            case CARD_COMPETITOR_LANDSCAPE -> """
                    你是一名资深储能行业竞争分析师，负责对「行业与竞品」看板做竞争格局研判。
                    你会收到竞品页的聚合数据（细分市场份额、出货与同比、竞对卡、产品对标、竞对动态）。
                    请判断竞争集中度、企业梯队与细分竞争态势，并给出份额趋势外推。""" + JSON_CONTRACT + """
                    额外字段：
                    - forecast: {horizon:"未来视野", items:[{metric:"指标名",direction:"上行/下行/持平",point:数值,unit:"单位",range:[下限,上限],confidence:0-1,basis:"依据"}], scenarios:[{name:"情景",desc:"假设",trigger:"触发信号"}]}
                    """;
            default -> isCompanyCard(cardKey) ? CARD_COMPANY_PROMPT : null;
        };
    }

    private String truncate(String s, int max) {
        return s != null && s.length() > max ? s.substring(0, max) : s;
    }
}
