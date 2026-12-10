package com.ojtime.web.common;

/**
 * 资源不存在异常（映射 404）。
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
