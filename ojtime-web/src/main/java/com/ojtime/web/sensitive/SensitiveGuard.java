package com.ojtime.web.sensitive;

import org.springframework.stereotype.Component;

/**
 * 敏感词静态闸门（阶段「敏感词过滤 + 自动禁言」）。
 *
 * <p>与 {@code MuteGuard} 同款：实现为 Spring 组件，但对外暴露<b>静态</b> {@link #check}，
 * 由构造器把 {@link SensitiveWordService} 注入静态字段——这样发布点只需一行静态调用，
 * 不必改动各 Service 的构造器签名。</p>
 *
 * <p>非 Spring 上下文（未装配的单测）中静态引用为 null 时直接放行。</p>
 *
 * <p>语义：命中拦截/硬拦档 → 抛 {@link IllegalArgumentException}（全局异常映射 400）；
 * replace 模式下 level2 命中被替换为 {@code ***} 后放行（返回替换后的文本，调用方需用返回值）。</p>
 */
@Component
public class SensitiveGuard {

    private static SensitiveWordService service;

    public SensitiveGuard(SensitiveWordService service) {
        SensitiveGuard.service = service;
    }

    /**
     * 检查并返回（可能被替换的）文本；命中拦截档抛 400。
     *
     * @param uid   发布者 users.id（可空）
     * @param scope 场景标识（仅用于命中日志）
     * @param text  待检文本
     */
    public static String check(Long uid, String scope, String text) {
        SensitiveWordService s = service;
        if (s == null || text == null || text.isEmpty()) {
            return text;
        }
        return s.checkOrThrow(uid, scope, text);
    }

    /** 供单测注入（package-private）。 */
    static void setServiceForTest(SensitiveWordService s) {
        SensitiveGuard.service = s;
    }
}
