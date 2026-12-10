package com.ojtime.web.auth;

/**
 * 未认证异常（映射 401）。用于服务层需要登录但未登录的场景。
 */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
