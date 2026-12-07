package com.example.ums.content.service;

import com.example.ums.content.dto.AnalysisInsightDto;

/**
 * 分析中心卡片级 AI 分析读侧：只读最近一次成功记录，绝不触发 LLM。
 *
 * <p>独立于生成服务（{@link AnalysisInsightService}）单独成 bean，
 * 供市场 / 竞品查询服务注入，避免「查询 → 生成 → 查询」的循环依赖。
 */
public interface AnalysisInsightReader {

    /** 取某卡片最近一次成功生成的 AI 分析；未生成 / 失败返回 null（前端回退静态文案） */
    AnalysisInsightDto getLatest(String cardKey);
}
