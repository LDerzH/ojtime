package com.ojtime.web.common;

/**
 * 上游服务异常（映射 HTTP 502）。用于 AI 大模型接口调用失败等场景。
 */
public class BadGatewayException extends RuntimeException {

    public BadGatewayException(String message) {
        super(message);
    }

    public BadGatewayException(String message, Throwable cause) {
        super(message, cause);
    }
}
