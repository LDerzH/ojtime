package com.ojtime.web.ratelimit;

import org.springframework.stereotype.Component;

/**
 * 限流静态闸门（阶段 142「限流联动」）。
 *
 * <p>与 {@code MuteGuard} / {@code SensitiveGuard} 同款：实现为 Spring 组件，但对外暴露<b>静态</b>
 * 方法，由构造器把 {@link RateLimitService} 注入静态字段 —— 挂接点只需一行静态调用，无需改动各
 * Service 的构造器签名。</p>
 *
 * <p>非 Spring 上下文（未装配的单测）中静态引用为 null 时直接放行。</p>
 */
@Component
public class RateLimitGuard {

    private static RateLimitService service;

    public RateLimitGuard(RateLimitService service) {
        RateLimitGuard.service = service;
    }

    /**
     * 操作入口闸门：命中限流 → 抛 {@code TooManyRequestsException}（429）；否则登记本次操作。
     *
     * @param uid   操作者 users.id（可空 → 放行）
     * @param scope 作用域（见 {@link RateScope}）
     */
    public static void check(Long uid, String scope) {
        RateLimitService s = service;
        if (s == null) {
            return;
        }
        s.check(uid, scope);
    }

    /** 敏感词命中后施加联动限流（best-effort，绝不抛异常）。 */
    public static void onSensitiveHit(Long uid) {
        RateLimitService s = service;
        if (s == null) {
            return;
        }
        s.applySensitive(uid);
    }

    /** 供单测注入（package-private）。 */
    static void setServiceForTest(RateLimitService s) {
        RateLimitGuard.service = s;
    }
}
