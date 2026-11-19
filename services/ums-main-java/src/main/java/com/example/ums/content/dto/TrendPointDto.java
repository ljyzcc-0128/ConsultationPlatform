package com.example.ums.content.dto;

/** 月度趋势点（month=YYYY-MM + 维度 + 条数），前端透视成柱图 / 堆叠图。 */
public record TrendPointDto(String month, String dimension, long count) {
}
