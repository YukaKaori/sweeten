package com.sweeten.common.web;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * 进程内的固定窗口限流计数器（登录、顾客商城敏感接口共用）。
 * <p>
 * <b>只在单个应用进程内计数</b>：多实例部署时每个实例各自计数，实际阈值约为"配置值 × 实例数"；
 * 需要跨实例共享计数时应改为 Redis 等共享存储实现（见 docs/DEPLOYMENT.md「限流」）。
 * 当前是单门店、单实例部署，进程内计数足够，也不会因 Redis 故障而失效。
 * <p>
 * 固定窗口在窗口交界处最多允许约 2 倍的瞬时突发，作为防枚举 / 防刷单的第一道闸门可以接受。
 * 计数表在规模超过 {@link #CLEANUP_THRESHOLD} 时清理已过期的窗口，大量不同的 IP / 手机号不会无限占用内存。
 */
@Component
public class RateLimiter {

    /** 计数表超过该规模时清理过期窗口 */
    static final int CLEANUP_THRESHOLD = 20_000;

    /**
     * 一条限流规则：同一个 key 在 window 内最多 limit 次。
     *
     * @param name 规则名，同时作为计数键前缀（不同规则互不影响）
     */
    public record Rule(String name, int limit, Duration window) {
        public Rule {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(window, "window");
            if (limit < 1 || window.isNegative() || window.isZero()) {
                throw new IllegalArgumentException("invalid rate limit rule: " + name);
            }
        }
    }

    /** 判定结果；被拒时 retryAfterSeconds 为距离窗口重置的秒数（至少 1） */
    public record Decision(boolean allowed, long retryAfterSeconds) {
        static final Decision ALLOWED = new Decision(true, 0);
    }

    private static final class Window {
        final long expiresAt;
        final AtomicInteger count = new AtomicInteger();

        Window(long expiresAt) {
            this.expiresAt = expiresAt;
        }
    }

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final LongSupplier clock;

    public RateLimiter() {
        this(System::currentTimeMillis);
    }

    /** 测试用：注入可控的时钟（毫秒） */
    public RateLimiter(LongSupplier clock) {
        this.clock = clock;
    }

    /**
     * 计一次，并判断是否超限。被拒绝的请求同样计数——在窗口内持续刷接口不会提前解封。
     */
    public Decision tryAcquire(Rule rule, String key) {
        long now = clock.getAsLong();
        Window window = current(rule, key, now);
        int count = window.count.incrementAndGet();
        return count <= rule.limit() ? Decision.ALLOWED : rejected(window, now);
    }

    /**
     * 只检查、不计数：窗口内的计数已达到上限时拒绝。用于"失败才计数"的规则（如查单失败次数）。
     */
    public Decision peek(Rule rule, String key) {
        long now = clock.getAsLong();
        Window window = windows.get(compositeKey(rule, key));
        if (window == null || window.expiresAt <= now || window.count.get() < rule.limit()) {
            return Decision.ALLOWED;
        }
        return rejected(window, now);
    }

    /** 只计数、不判断（配合 {@link #peek}：先检查，失败后再记一次） */
    public void record(Rule rule, String key) {
        long now = clock.getAsLong();
        current(rule, key, now).count.incrementAndGet();
    }

    /** 当前计数表规模（测试与监控用） */
    int size() {
        return windows.size();
    }

    private Window current(Rule rule, String key, long now) {
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(w -> w.expiresAt <= now);
        }
        return windows.compute(compositeKey(rule, key), (k, w) ->
                w == null || w.expiresAt <= now ? new Window(now + rule.window().toMillis()) : w);
    }

    private static Decision rejected(Window window, long now) {
        long seconds = Math.max(1, (window.expiresAt - now + 999) / 1000);
        return new Decision(false, seconds);
    }

    private static String compositeKey(Rule rule, String key) {
        return rule.name() + '|' + (key == null ? "" : key);
    }
}
