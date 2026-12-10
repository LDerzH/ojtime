package com.ojtime.web.auth;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 从 SecurityContext 读取当前登录用户的工具类。
 */
public final class AuthUtils {

    private AuthUtils() {
    }

    /**
     * 取当前登录用户，未登录返回 null。
     */
    public static CurrentUser currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CurrentUser cu) {
            return cu;
        }
        return null;
    }

    /**
     * 取当前登录用户，未登录抛 {@link UnauthorizedException}（映射 401）。
     */
    public static CurrentUser requireUser() {
        CurrentUser cu = currentUser();
        if (cu == null) {
            throw new UnauthorizedException("未登录或 token 失效");
        }
        return cu;
    }
}
