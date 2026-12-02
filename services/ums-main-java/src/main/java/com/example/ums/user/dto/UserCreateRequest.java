package com.example.ums.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record UserCreateRequest(
        @NotBlank(message = "用户名不能为空") String username,
        String displayName,
        @Email(message = "邮箱格式不正确") String email,
        List<String> roles,
        String status,
        String provider,
        String department,
        String departmentName,
        @Size(min = 6, message = "密码长度至少 6 位") String password) {
}
