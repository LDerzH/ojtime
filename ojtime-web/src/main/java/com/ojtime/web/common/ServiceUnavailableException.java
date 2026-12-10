package com.ojtime.web.common;

/**
 * 服务不可用异常（映射 HTTP 503）。用于 AI 答疑未开启 / 未配置等场景。
 */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message) {
        super(message);
    }
}
