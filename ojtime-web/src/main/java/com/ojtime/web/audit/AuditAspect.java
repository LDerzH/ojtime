package com.ojtime.web.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ojtime.web.audit.entity.AuditLog;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * 审计切面（阶段57）：拦截所有标注 {@link Audit} 的写操作 Service 方法，
 * 统一记录动作 / 目标 / 成功与否 / 改前改后 / 操作人 / IP。
 *
 * <p><b>不影响主流程</b>：记录日志的任何异常都被吞掉并 {@code log.warn}，绝不改变业务结果。</p>
 *
 * <p><b>事务顺序</b>：本切面 {@code @Order(HIGHEST_PRECEDENCE)}，位于 {@code @Transactional}
 * 之外（更外层）。因此业务事务回滚（操作失败）后，审计仍会以独立事务落库，
 * 保证「失败的操作也留痕」。</p>
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AuditAspect {

    private static final Logger log = LoggerFactory.getLogger(AuditAspect.class);

    private final AuditService auditService;

    public AuditAspect(AuditService auditService) {
        this.auditService = auditService;
    }

    @Around("@annotation(com.ojtime.web.audit.Audit)")
    public Object aroundAop(ProceedingJoinPoint pjp) throws Throwable {
        Audit audit = resolveAudit(pjp);
        if (audit == null) {
            return pjp.proceed();
        }
        return around(pjp, audit);
    }

    /** 实际切面逻辑（供 AOP 与单测调用；单测可直接传入构造好的注解）。 */
    Object around(ProceedingJoinPoint pjp, Audit audit) throws Throwable {
        long start = System.currentTimeMillis();
        Object result = null;
        Throwable error = null;
        try {
            result = pjp.proceed();
            return result;
        } catch (Throwable t) {
            error = t;
            throw t;
        } finally {
            try {
                if (error != null || !AuditContext.isUnchanged()) {
                    persist(pjp, audit, result, error, System.currentTimeMillis() - start);
                }
            } catch (Exception e) {
                log.warn("审计日志记录失败（不影响主流程）: action={} err={}", audit.action(), e.toString());
            } finally {
                AuditContext.clear();
            }
        }
    }

    /** 从连接点解析 {@link Audit} 注解（方法级优先，其次类级）。 */
    private Audit resolveAudit(ProceedingJoinPoint pjp) {
        MethodSignature ms = (MethodSignature) pjp.getSignature();
        Method m = ms.getMethod();
        Audit a = m.getAnnotation(Audit.class);
        if (a == null && pjp.getTarget() != null) {
            a = org.springframework.aop.support.AopUtils.getMostSpecificMethod(m, pjp.getTarget().getClass())
                    .getAnnotation(Audit.class);
        }
        return a;
    }

    private void persist(ProceedingJoinPoint pjp, Audit audit, Object result,
                         Throwable error, long durationMs) {
        Object[] args = pjp.getArgs();

        ObjectNode detail = AuditJson.newObjectNode();
        ArrayNode argsNode = detail.putArray("args");
        if (args != null) {
            for (Object a : args) {
                argsNode.add(AuditJson.sanitize(a));
            }
        }
        // 业务侧主动塞入的明细（如 before 快照）
        Map<String, JsonNode> ctx = AuditContext.drain();
        if (ctx != null) {
            for (Map.Entry<String, JsonNode> e : ctx.entrySet()) {
                detail.set(e.getKey(), e.getValue());
            }
        }
        if (result != null) {
            detail.set("result", AuditJson.sanitize(result));
        }
        detail.put("durationMs", durationMs);
        if (error != null) {
            detail.put("error", error.getClass().getSimpleName()
                    + ": " + (error.getMessage() == null ? "" : error.getMessage()));
        }

        CurrentUser cu = safeCurrentUser();

        String targetId = AuditContext.drainTargetId();
        if (targetId == null) {
            targetId = resolveTargetId(audit, args, result);
        }
        String targetName = AuditContext.drainTargetName();
        if (targetName == null) {
            targetName = resolveTargetName(result);
        }

        AuditLog entry = new AuditLog();
        entry.setActorId(cu == null ? null : cu.id());
        entry.setActorName(cu == null ? null : cu.username());
        entry.setAction(audit.action());
        entry.setTargetType(audit.targetType().isBlank() ? null : audit.targetType());
        entry.setTargetId(targetId);
        entry.setTargetName(targetName);
        entry.setSuccess(error == null);
        entry.setDetail(AuditJson.toJson(detail));
        entry.setIp(resolveIp());

        auditService.record(entry);
    }

    // ------------------------------------------------------------------
    // 目标解析
    // ------------------------------------------------------------------

    private static String resolveTargetId(Audit audit, Object[] args, Object result) {
        int idx = audit.idArg();
        if (args != null && idx >= 0 && idx < args.length) {
            Object v = args[idx];
            if (v != null && (v instanceof Number || v instanceof CharSequence)) {
                return String.valueOf(v);
            }
        }
        Object id = invokeGetter(result, "getId");
        if (id != null) {
            return String.valueOf(id);
        }
        Object key = invokeGetter(result, "getKey");
        if (key != null) {
            return String.valueOf(key);
        }
        return null;
    }

    private static String resolveTargetName(Object result) {
        for (String getter : new String[]{"getTitle", "getName", "getUsername", "getDisplayName"}) {
            Object v = invokeGetter(result, getter);
            if (v != null) {
                String s = String.valueOf(v);
                if (!s.isBlank()) {
                    return s.length() > 160 ? s.substring(0, 160) : s;
                }
            }
        }
        return null;
    }

    private static Object invokeGetter(Object target, String method) {
        if (target == null) {
            return null;
        }
        try {
            Method m = target.getClass().getMethod(method);
            return m.invoke(target);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 操作人 / IP
    // ------------------------------------------------------------------

    private static CurrentUser safeCurrentUser() {
        try {
            return AuthUtils.currentUser();
        } catch (Exception e) {
            return null;
        }
    }

    private static String resolveIp() {
        try {
            RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
            if (attrs instanceof ServletRequestAttributes sra) {
                HttpServletRequest req = sra.getRequest();
                String xff = req.getHeader("X-Forwarded-For");
                if (xff != null && !xff.isBlank()) {
                    String first = xff.split(",")[0].trim();
                    if (!first.isEmpty()) {
                        return first;
                    }
                }
                String realIp = req.getHeader("X-Real-IP");
                if (realIp != null && !realIp.isBlank()) {
                    return realIp.trim();
                }
                return req.getRemoteAddr();
            }
        } catch (Exception ignored) {
            // 非 Web 上下文（如定时任务 / 判题线程）→ 无 IP
        }
        return null;
    }
}
