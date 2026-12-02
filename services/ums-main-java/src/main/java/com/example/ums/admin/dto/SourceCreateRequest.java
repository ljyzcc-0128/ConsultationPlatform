package com.example.ums.admin.dto;

import jakarta.validation.constraints.NotBlank;

/** 信源新增请求（必填字段由 Bean Validation 校验，业务唯一性校验由 Service 层执行）。 */
public record SourceCreateRequest(
        @NotBlank(message = "信源 ID 不能为空") String sourceId,
        @NotBlank(message = "信源名称不能为空") String sourceName,
        String region,
        String sourceType,
        @NotBlank(message = "入口 URL 不能为空") String entryUrl,
        String language,
        Boolean crawlEnabled,
        String crawlFrequency,
        String priority,
        Integer credibilityTier,
        Boolean pagination,
        Boolean fetchDetail,
        Boolean dateFilter,
        String category,
        String remark) {
}
