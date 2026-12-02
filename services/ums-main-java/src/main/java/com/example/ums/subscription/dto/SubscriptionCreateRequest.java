package com.example.ums.subscription.dto;

import com.example.ums.common.validation.OnCreate;
import jakarta.validation.constraints.NotBlank;

/**
 * 订阅新增/更新共用请求：type/value 仅在新增时必填（OnCreate 分组），
 * 更新时 null 字段不更新，保持原有部分更新行为。
 */
public record SubscriptionCreateRequest(
        @NotBlank(message = "订阅类型不能为空", groups = OnCreate.class) String type,
        @NotBlank(message = "订阅值不能为空", groups = OnCreate.class) String value,
        String frequency,
        String channel,
        Boolean enabled) {}
