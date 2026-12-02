package com.example.ums.security.web;

import com.example.ums.config.GlobalExceptionHandler;
import com.example.ums.security.AuthenticationService;
import com.example.ums.security.LoginResponse;
import com.example.ums.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 认证接口测试：standalone MockMvc（不加载 Spring 上下文，规避主类 @MapperScan
 * 在切片环境缺 SqlSessionFactory 的问题），装配真实的 GlobalExceptionHandler，
 * 验证 Controller + 全局异常处理器的异常转换契约。
 */
class AuthControllerTest {

    private MockMvc mockMvc;
    private AuthenticationService authenticationService;

    @BeforeEach
    void setUp() {
        authenticationService = Mockito.mock(AuthenticationService.class);
        AuthController controller = new AuthController(authenticationService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter())
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("登录成功返回 200 + token")
    void loginSuccess() throws Exception {
        when(authenticationService.login(any())).thenReturn(new LoginResponse(
                "jwt-token", new UserPrincipal("u-1", "admin", "管理员", List.of("ADMIN"), "LOCAL", null)));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"credential\":\"Admin@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("jwt-token"))
                .andExpect(jsonPath("$.user.username").value("admin"));
    }

    @Test
    @DisplayName("认证失败（BadCredentialsException）→ 401 + {\"error\":...}")
    void loginFailureReturns401() throws Exception {
        when(authenticationService.login(any()))
                .thenThrow(new BadCredentialsException("用户名或密码错误"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"credential\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("用户名或密码错误"))
                .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    }

    @Test
    @DisplayName("空参数登录 → 400 + Bean Validation 消息")
    void loginValidationFailureReturns400() throws Exception {
        // 两字段同时为空时 ConstraintViolation 集合无序，任一字段消息在前均合法
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"credential\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(
                        org.hamcrest.Matchers.anyOf(
                                org.hamcrest.Matchers.equalTo("用户名不能为空"),
                                org.hamcrest.Matchers.equalTo("密码不能为空"))))
                .andExpect(jsonPath("$.code").value("PARAM_ERROR"));
    }

    @Test
    @DisplayName("请求体 JSON 非法 → 400")
    void malformedJsonReturns400() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("请求体格式错误"));
    }

    @Test
    @DisplayName("无认证上下文访问 /api/auth/me → 401")
    void meWithoutPrincipalReturns401() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("未登录"));
    }
}
