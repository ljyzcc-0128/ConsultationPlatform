package com.example.ums.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 管理员设置/重置用户密码请求。 */
public record UserPasswordRequest(
        @NotBlank(message = "密码不能为空")
        @Size(min = 6, message = "密码长度至少 6 位") String password) {
}
