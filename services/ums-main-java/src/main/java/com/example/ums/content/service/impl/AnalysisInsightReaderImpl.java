package com.example.ums.content.service.impl;

import com.example.ums.content.dto.AnalysisInsightDto;
import com.example.ums.content.service.AnalysisInsightReader;
import com.example.ums.processing.mapper.AnalysisInsightMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 卡片级 AI 分析读侧实现：只读 cp_analysis_insight 最近一次 SUCCESS 行，零 LLM 调用。
 */
@Service
@RequiredArgsConstructor
public class AnalysisInsightReaderImpl implements AnalysisInsightReader {

    private final AnalysisInsightMapper analysisInsightMapper;
    private final ObjectMapper objectMapper;

    @Override
    public AnalysisInsightDto getLatest(String cardKey) {
        return AnalysisInsightDto.from(analysisInsightMapper.selectLatest(cardKey), objectMapper);
    }
}
