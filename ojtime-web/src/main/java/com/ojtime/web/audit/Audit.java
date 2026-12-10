package com.ojtime.web.audit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 审计埋点注解（阶段57）。
 *
 * <p>标注在<b>关键写操作</b>的 Service 方法上，由 {@link AuditAspect} 统一在方法执行前后记录
 * 「谁 / 何时 / 对什么 / 做了什么 / 成功与否 / 改前改后」。</p>
 *
 * <p>使用示例：</p>
 * <pre>{@code
 * @Audit(action = "problem.update", targetType = "problem", idArg = 0)
 * public ProblemVO update(Long id, ProblemUpdateRequest req) { ... }
 * }</pre>
 *
 * <p>注意：</p>
 * <ul>
 *   <li>只对「增删改」埋点；纯查询不埋。</li>
 *   <li>切面记录日志失败<b>绝不</b>影响业务（内部 try/catch 吞掉并 warn）。</li>
 *   <li>敏感字段（password / token / apiKey 等）由 {@link AuditJson} 自动脱敏，绝不入日志。</li>
 * </ul>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Audit {

    /** 动作标识，如 {@code problem.create} / {@code user.update} / {@code coin.adjust}。 */
    String action();

    /** 目标类型，如 {@code problem} / {@code user} / {@code contest}。 */
    String targetType() default "";

    /**
     * 目标 id 所在的方法实参下标（从 0 起）。
     *
     * <p>常见形态：{@code update(Long id, XxxRequest req)} → {@code idArg = 0}；
     * {@code exchange(Long userId, Long goodsId, Integer qty)} → {@code idArg = 1}。
     * 取 {@code -1}（默认）表示不指定，切面会尝试从返回值里读取 {@code getId()/getKey()}。</p>
     */
    int idArg() default -1;
}
