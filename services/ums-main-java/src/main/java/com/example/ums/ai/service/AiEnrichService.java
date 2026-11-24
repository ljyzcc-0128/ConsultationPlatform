package com.example.ums.ai.service;

/**
 * AI 加工编排：读正文 → 摘要/分类 → 回写 cp_news → 去重聚。
 */
public interface AiEnrichService {

    /**
     * 加工单条资讯。
     * SKIPPED（AI 未配置/正文为空）正常返回；加工失败抛异常（由调用方决定重试/记录）。
     */
    void enrich(String articleId);
}
