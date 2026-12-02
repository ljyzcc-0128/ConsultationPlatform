package com.example.ums.security.web;

import com.example.ums.security.AuthenticationService;
import com.example.ums.security.LoginRequest;
import com.example.ums.security.LoginResponse;
import com.example.ums.security.SecurityContextHelper;
import com.example.ums.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationService authService;

    /**
     * 登录。认证失败（BadCredentialsException）与业务异常由 GlobalExceptionHandler 统一返回 401。
     */
    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest req) {
        return authService.login(req);
    }

    /**
     * 当前登录用户信息（SSO 落地页凭 token 激活本地登录态时调用）。
     */
    @GetMapping("/me")
    public UserPrincipal me() {
        UserPrincipal principal = SecurityContextHelper.currentUser();
        if (principal == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNAUTHORIZED, "未登录");
        }
        return principal;
    }
}
