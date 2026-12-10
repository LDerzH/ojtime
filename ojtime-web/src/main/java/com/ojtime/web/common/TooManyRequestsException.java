package com.ojtime.web.common;

/**
 * 请求过于频繁异常（映射 HTTP 429）。用于 AI 答疑超每日上限等场景。
 */
public class TooManyRequestsException extends RuntimeException {

    public TooManyRequestsException(String message) {
        super(message);
    }
}
