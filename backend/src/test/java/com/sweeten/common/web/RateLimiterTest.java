package com.sweeten.common.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("进程内限流计数器")
class RateLimiterTest {

    private final AtomicLong now = new AtomicLong(1_000_000L);
    private final RateLimiter limiter = new RateLimiter(now::get);
    private final RateLimiter.Rule threePerMinute = new RateLimiter.Rule("test", 3, Duration.ofMinutes(1));

    @Test
    @DisplayName("窗口内超过上限即拒绝，并给出距窗口重置的秒数；窗口过后自动恢复")
    void rejectsAboveLimitAndRecoversAfterWindow() {
        for (int i = 0; i < 3; i++) {
            assertTrue(limiter.tryAcquire(threePerMinute, "k").allowed());
        }
        now.addAndGet(10_000);
        RateLimiter.Decision rejected = limiter.tryAcquire(threePerMinute, "k");
        assertFalse(rejected.allowed());
        assertEquals(50, rejected.retryAfterSeconds());

        now.addAndGet(50_000);
        assertTrue(limiter.tryAcquire(threePerMinute, "k").allowed(), "新窗口应重新计数");
    }

    @Test
    @DisplayName("不同的 key、不同的规则互不影响")
    void keysAndRulesAreIndependent() {
        RateLimiter.Rule other = new RateLimiter.Rule("other", 1, Duration.ofMinutes(1));
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire(threePerMinute, "a");
        }
        assertFalse(limiter.tryAcquire(threePerMinute, "a").allowed());
        assertTrue(limiter.tryAcquire(threePerMinute, "b").allowed());
        assertTrue(limiter.tryAcquire(other, "a").allowed());
    }

    @Test
    @DisplayName("peek 只检查不计数；record 只计数——用于\"失败才计数\"的规则")
    void peekAndRecordSupportFailureOnlyCounting() {
        assertTrue(limiter.peek(threePerMinute, "phone").allowed());
        assertTrue(limiter.peek(threePerMinute, "phone").allowed(), "peek 不应占用额度");
        for (int i = 0; i < 3; i++) {
            limiter.record(threePerMinute, "phone");
        }
        assertFalse(limiter.peek(threePerMinute, "phone").allowed());
    }

    @Test
    @DisplayName("大量不同 key 时清理过期窗口，计数表规模有上限（防内存耗尽）")
    void expiredWindowsAreCleanedUp() {
        for (int i = 0; i <= RateLimiter.CLEANUP_THRESHOLD; i++) {
            limiter.tryAcquire(threePerMinute, "ip-" + i);
        }
        assertTrue(limiter.size() > RateLimiter.CLEANUP_THRESHOLD);
        now.addAndGet(Duration.ofMinutes(2).toMillis());
        limiter.tryAcquire(threePerMinute, "fresh");
        assertEquals(1, limiter.size());
    }

    @Test
    @DisplayName("非法规则在构造时即报错")
    void rejectsInvalidRules() {
        assertThrows(IllegalArgumentException.class, () -> new RateLimiter.Rule("x", 0, Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> new RateLimiter.Rule("x", 1, Duration.ZERO));
    }
}
