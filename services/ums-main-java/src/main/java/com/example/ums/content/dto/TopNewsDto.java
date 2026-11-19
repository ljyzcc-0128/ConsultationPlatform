package com.example.ums.content.dto;

import java.time.LocalDate;

/** 分析中心 Top 高重要性资讯行（join cp_news），点击后前端跳资讯中心对应筛选。 */
public record TopNewsDto(
        String articleId,
        String title,
        String summary,
        String sourceName,
        LocalDate publishDate,
        String region,
        Integer importanceScore) {
}
