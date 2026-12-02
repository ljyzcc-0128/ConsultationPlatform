package com.example.ums.security;

import com.example.ums.common.exception.BusinessException;
import com.example.ums.common.exception.ErrorCode;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class AuthenticationServiceImpl implements AuthenticationService {
    private final Map<String, AuthenticationProvider> providers;
    private final JwtTokenProvider jwtTokenProvider;
    private final MeterRegistry meterRegistry;

    public AuthenticationServiceImpl(List<AuthenticationProvider> providers,
                                     JwtTokenProvider jwtTokenProvider,
                                     MeterRegistry meterRegistry) {
        this.providers = providers.stream().collect(Collectors.toMap(AuthenticationProvider::providerId, p -> p));
        this.jwtTokenProvider = jwtTokenProvider;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public LoginResponse login(LoginRequest req) {
        String providerId = req.provider() != null ? req.provider() : "LOCAL";
        AuthenticationProvider provider = providers.get(providerId);
        if (provider == null) throw new BusinessException(ErrorCode.UNAUTHORIZED, "不支持的认证方式: " + providerId);
        AuthenticationRequest authReq = new AuthenticationRequest(req.provider(), req.username(), req.credential());
        try {
            UserPrincipal principal = provider.authenticate(authReq);
            meterRegistry.counter("ums.auth.login", "result", "success").increment();
            String token = jwtTokenProvider.generate(principal);
            return new LoginResponse(token, principal);
        } catch (RuntimeException e) {
            // 低基数 tag：认证失败按 provider 记数（不携带 username，避免无界标签）
            meterRegistry.counter("ums.auth.login", "result", "denied", "provider", providerId).increment();
            throw e;
        }
    }
}
