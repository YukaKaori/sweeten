package com.sweeten.common.exception;

/**
 * 429 请求过于频繁（限流）。GlobalExceptionHandler 统一返回 429 + Retry-After 头。
 */
public class TooManyRequestsException extends RuntimeException {

    /** 统一的提示语（登录与顾客商城接口一致，不透露具体规则） */
    public static final String MESSAGE = "请求过于频繁，请稍后再试";

    private final long retryAfterSeconds;

    public TooManyRequestsException(long retryAfterSeconds) {
        super(MESSAGE);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
