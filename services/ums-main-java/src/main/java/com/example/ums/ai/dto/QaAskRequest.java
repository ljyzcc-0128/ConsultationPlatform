package com.example.ums.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 智能问答请求（POST /api/v1/qa/ask）。
 */
public record QaAskRequest(
        @NotBlank(message = "问题不能为空")
        @Size(max = 2000, message = "问题长度不能超过 2000 字符") String question) {
}
