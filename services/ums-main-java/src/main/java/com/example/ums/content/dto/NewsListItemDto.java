package com.example.ums.content.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 时间线列表项（窄表，不含正文；region/dimension/importanceScore 为 AI 分析
 * 字段，未加工的资讯为 null）。
 */
public record NewsListItemDto(
        String articleId,
        String sourceId,
        String sourceName,
        String title,
        String originalUrl,
        LocalDate publishDate,
        LocalDateTime publishTime,
        String author,
        String language,
        List<String> category,
        String summary,
        String duplicateGroupId,
        /** AI 分析：区域（中东/拉美/北美/欧洲/中国/亚太），未加工为 null */
        String region,
        /** AI 分析：维度（四维度枚举），未加工为 null */
        String dimension,
        /** AI 重要性评分 0-100，未加工为 null */
        Integer importanceScore) {
}
