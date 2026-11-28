package com.sweeten.common.web;

import com.sweeten.common.exception.TooManyRequestsException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;

/**
 * 登录限流拦截器 — 1 分钟内同一 IP 最多 10 次登录尝试（进程内计数，见 {@link RateLimiter}）。
 * <p>
 * 客户端 IP 的取法见 {@link ClientIpResolver}（默认不信任 X-Forwarded-For）。
 * 超限时抛出 {@link TooManyRequestsException}，由 GlobalExceptionHandler 返回 429 + Retry-After，
 * 与顾客商城接口的限流响应一致。
 */
@Slf4j
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    static final RateLimiter.Rule LOGIN_PER_IP = new RateLimiter.Rule("login:ip", 10, Duration.ofMinutes(1));

    private final RateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;

    public RateLimitInterceptor(RateLimiter rateLimiter, ClientIpResolver clientIpResolver) {
        this.rateLimiter = rateLimiter;
        this.clientIpResolver = clientIpResolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String ip = clientIpResolver.resolve(request);
        RateLimiter.Decision decision = rateLimiter.tryAcquire(LOGIN_PER_IP, ip);
        if (!decision.allowed()) {
            log.warn("登录限流触发, IP: {}", ip);
            throw new TooManyRequestsException(decision.retryAfterSeconds());
        }
        return true;
    }
}
