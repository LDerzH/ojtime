package com.ojtime.web.audit;

import com.ojtime.web.audit.entity.AuditLog;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.annotation.Annotation;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link AuditAspect} 测试（阶段57，Mockito）：成功 / 失败留痕、目标解析、ctx 合并。
 */
class AuditAspectTest {

    private AuditService auditService;
    private AuditAspect aspect;

    @BeforeEach
    void setUp() {
        auditService = mock(AuditService.class);
        aspect = new AuditAspect(auditService);
        SecurityContextHolder.clearContext();
        AuditContext.clear();
    }

    @AfterEach
    void tearDown() {
        AuditContext.clear();
    }

    /** 构造一个 {@link Audit} 注解实例。 */
    private static Audit audit(String action, String targetType, int idArg) {
        return new Audit() {
            @Override
            public String action() {
                return action;
            }

            @Override
            public String targetType() {
                return targetType;
            }

            @Override
            public int idArg() {
                return idArg;
            }

            @Override
            public Class<? extends Annotation> annotationType() {
                return Audit.class;
            }
        };
    }

    @Test
    void 成功操作记录成功与目标id() throws Throwable {
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        when(pjp.getArgs()).thenReturn(new Object[]{7L});
        Object ret = new Object();
        when(pjp.proceed()).thenReturn(ret);

        Object out = aspect.around(pjp, audit("problem.update", "problem", 0));

        assertEquals(ret, out);
        ArgumentCaptor<AuditLog> cap = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditService).record(cap.capture());
        AuditLog e = cap.getValue();
        assertTrue(e.getSuccess());
        assertEquals("problem.update", e.getAction());
        assertEquals("problem", e.getTargetType());
        assertEquals("7", e.getTargetId());
    }

    @Test
    void 失败操作记录失败并透传异常() throws Throwable {
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        when(pjp.getArgs()).thenReturn(new Object[]{});
        when(pjp.proceed()).thenAnswer(inv -> {
            throw new IllegalStateException("boom");
        });

        assertThrows(IllegalStateException.class,
                () -> aspect.around(pjp, audit("user.update", "user", -1)));

        ArgumentCaptor<AuditLog> cap = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditService).record(cap.capture());
        assertFalse(cap.getValue().getSuccess());
        assertTrue(cap.getValue().getDetail().contains("IllegalStateException"));
    }

    @Test
    void ctx中的before快照并入detail() throws Throwable {
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        when(pjp.getArgs()).thenReturn(new Object[]{1L});
        when(pjp.proceed()).thenReturn(new Object());

        AuditContext.before(Map.of("title", "旧标题"));
        AuditContext.put("changedKeys", java.util.List.of("title"));

        aspect.around(pjp, audit("banner.update", "banner", 0));

        ArgumentCaptor<AuditLog> cap = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditService).record(cap.capture());
        String detail = cap.getValue().getDetail();
        assertTrue(detail.contains("before"));
        assertTrue(detail.contains("旧标题"));
        assertTrue(detail.contains("changedKeys"));
    }

    @Test
    void ctx可覆盖目标id与名称() throws Throwable {
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        when(pjp.getArgs()).thenReturn(new Object[]{5L});
        when(pjp.proceed()).thenReturn(null);

        AuditContext.targetId("stu01");
        AuditContext.targetName("stu01");

        aspect.around(pjp, audit("user.password.reset", "user", 0));

        ArgumentCaptor<AuditLog> cap = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditService).record(cap.capture());
        assertEquals("stu01", cap.getValue().getTargetId());
        assertEquals("stu01", cap.getValue().getTargetName());
    }

    @Test
    void 返回对象的目标名被解析() throws Throwable {
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        when(pjp.getArgs()).thenReturn(new Object[]{});
        when(pjp.proceed()).thenReturn(new Named());

        aspect.around(pjp, audit("banner.create", "banner", -1));

        ArgumentCaptor<AuditLog> cap = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditService).record(cap.capture());
        assertEquals("首页横幅", cap.getValue().getTargetName());
    }

    /** 带 getTitle() 的返回值。 */
    public static class Named {
        public String getTitle() {
            return "首页横幅";
        }
    }
}
