package com.ojtime.web.auth.perm;

import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.role.RoleService;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link RealnameMasker} 单元测试（阶段55「身份标识」）。
 *
 * <p>可见性规则：看自己恒真名；看他人需「查看者是教师/管理员」<b>或</b>「被查看者是教师/管理员」；
 * 否则置空。</p>
 */
class RealnameMaskerTest {

    private static CurrentUser user(long id, Set<String> perms) {
        return new CurrentUser(id, "u" + id, 0, 0, perms);
    }

    /** 构造 masker，指定「教师/管理员」用户 id 集合。 */
    private static RealnameMasker maskerWithStaff(Set<Long> staffIds) {
        RoleService roleService = mock(RoleService.class);
        when(roleService.staffUserIds()).thenReturn(staffIds);
        RealnameMasker.clearRequestCache();
        return new RealnameMasker(roleService);
    }

    @Test
    void 匿名看不到任何真名() {
        RealnameMasker m = maskerWithStaff(Set.of());
        assertFalse(m.canSee(null, 2L));
        assertNull(m.mask("张三", 2L, null));
    }

    @Test
    void 学生看普通学生被置空() {
        RealnameMasker m = maskerWithStaff(Set.of());
        CurrentUser stu = user(1L, Set.of(PermKeys.DISCUSS_POST));
        assertFalse(m.canSee(stu, 2L));
        assertNull(m.mask("张三", 2L, stu));
    }

    @Test
    void 看自己恒保留真名() {
        RealnameMasker m = maskerWithStaff(Set.of());
        CurrentUser stu = user(1L, Set.of(PermKeys.DISCUSS_POST));
        assertTrue(m.canSee(stu, 1L));
        assertEquals("李四", m.mask("李四", 1L, stu));
    }

    @Test
    void 教师看他人可见真名() {
        RealnameMasker m = maskerWithStaff(Set.of());
        CurrentUser t = user(10L, Set.of(PermKeys.IDENTITY_TEACHER));
        assertTrue(m.canSee(t, 2L));
        assertEquals("张三", m.mask("张三", 2L, t));
    }

    @Test
    void 管理员看他人可见真名() {
        RealnameMasker m = maskerWithStaff(Set.of());
        CurrentUser a = user(11L, Set.of(PermKeys.IDENTITY_ADMIN));
        assertTrue(m.canSee(a, 2L));
    }

    @Test
    void 学生看教师也能看到真名() {
        // 被查看者(id=10)是教师 → 学生也能看到他的名字
        RealnameMasker m = maskerWithStaff(Set.of(10L));
        CurrentUser stu = user(1L, Set.of(PermKeys.DISCUSS_POST));
        assertTrue(m.canSee(stu, 10L));
        assertEquals("王老师", m.mask("王老师", 10L, stu));
    }

    @Test
    void 学生看非教师仍被置空() {
        RealnameMasker m = maskerWithStaff(Set.of(10L));
        CurrentUser stu = user(1L, Set.of(PermKeys.DISCUSS_POST));
        assertFalse(m.canSee(stu, 2L));
    }
}
