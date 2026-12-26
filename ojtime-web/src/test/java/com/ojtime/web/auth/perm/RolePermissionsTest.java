package com.ojtime.web.auth.perm;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RolePermissions} 纯逻辑单元测试：三档权限映射（学生/教师/管理员）。
 *
 * <p>断言的是「稳定事实」：三档权限点数量与学生档的全员点，
 * 以及教师 ⊆ 管理员、isUniversal 判定的边界。</p>
 */
class RolePermissionsTest {

    private static final Set<String> STUDENT_KEYS = RolePermissions.of(0);

    @Test
    void 学生可以查看自己的规划但没有教学权限() {
        assertEquals(29, STUDENT_KEYS.size());
        assertTrue(STUDENT_KEYS.contains(PermKeys.PLAN_USE));
        assertFalse(STUDENT_KEYS.contains(PermKeys.PLAN_BOARD_VIEW));
        assertFalse(STUDENT_KEYS.contains(PermKeys.PLAN_STATE_MANAGE));
        assertFalse(STUDENT_KEYS.contains(PermKeys.TOOL_MANAGE));
    }

    @Test
    void 教师持有教学权限但不能管理首页工具或修改规划状态() {
        Set<String> teacher = RolePermissions.of(10);
        assertEquals(75, teacher.size());
        assertTrue(teacher.containsAll(Set.of(PermKeys.PLAN_KP_MANAGE, PermKeys.PLAN_LABEL_MANAGE,
                PermKeys.PLAN_TEACH_MANAGE, PermKeys.PLAN_BOARD_VIEW)));
        assertFalse(teacher.contains(PermKeys.PLAN_STATE_MANAGE));
        assertFalse(teacher.contains(PermKeys.TOOL_MANAGE));
    }

    @Test
    void 管理员权限与目录一致() {
        assertEquals(PermCatalog.allKeys(), RolePermissions.of(100));
    }

    @Test
    void 教师档包含全部学生档权限点() {
        assertTrue(RolePermissions.of(10).containsAll(RolePermissions.of(0)));
    }

    @Test
    void 管理员档包含全部教师档权限点() {
        assertTrue(RolePermissions.of(100).containsAll(RolePermissions.of(10)));
    }

    @Test
    void 管理员专属点教师档不具备() {
        Set<String> teacher = RolePermissions.of(10);
        assertFalse(teacher.contains(PermKeys.PROBLEM_EDIT_ANY));
        assertFalse(teacher.contains(PermKeys.USER_MANAGE));
        assertFalse(teacher.contains(PermKeys.ROLE_MANAGE));
        assertFalse(teacher.contains(PermKeys.SYSTEM_SETTING));
        assertFalse(teacher.contains(PermKeys.COIN_ADJUST));
        assertTrue(RolePermissions.of(100).contains(PermKeys.PROBLEM_EDIT_ANY));
    }

    @Test
    void 教师档独有点学生不具备() {
        Set<String> student = RolePermissions.of(0);
        assertFalse(student.contains(PermKeys.PROBLEM_CREATE));
        assertFalse(student.contains(PermKeys.CONTEST_CREATE));
        assertFalse(student.contains(PermKeys.STATS_VIEW));
    }

    @Test
    void 零与教师分界线() {
        // 9 → 学生；10 → 教师；99 → 教师；100 → 管理员
        assertEquals(RolePermissions.of(0), RolePermissions.of(9));
        assertEquals(RolePermissions.of(10), RolePermissions.of(99));
        assertEquals(RolePermissions.of(100), RolePermissions.of(1000));
    }

    @Test
    void null按学生档处理() {
        assertSame(RolePermissions.of(0), RolePermissions.of(null));
        assertEquals(STUDENT_KEYS, RolePermissions.of(null));
        assertEquals(STUDENT_KEYS, RolePermissions.of(null));
    }

    @Test
    void of恒不返回null且只读() {
        Set<String> s = RolePermissions.of(0);
        assertThrows(UnsupportedOperationException.class, () -> s.add("x.y"));
        Set<String> a = RolePermissions.of(100);
        assertThrows(UnsupportedOperationException.class, () -> a.remove(PermKeys.AI_USE));
    }

    @Test
    void isUniversal只认学生全员点() {
        for (String k : STUDENT_KEYS) {
            assertTrue(RolePermissions.isUniversal(k), k + " 应为全员可达");
        }
        assertFalse(RolePermissions.isUniversal(PermKeys.PROBLEM_CREATE));
        assertFalse(RolePermissions.isUniversal(PermKeys.ROLE_MANAGE));
        assertFalse(RolePermissions.isUniversal(null));
        assertFalse(RolePermissions.isUniversal("不存在的权限点"));
    }

    // ---------------- 阶段48：权限点级「员工/管理员」判定（取代档位 permission>=10/100） ----------------

    @Test
    void 员工判定等价于旧档位不低于10() {
        // 旧教师/管理员档 → 员工
        assertTrue(RolePermissions.isStaff(RolePermissions.of(10)));
        assertTrue(RolePermissions.isStaff(RolePermissions.of(100)));
        // 旧学生档 → 非员工
        assertFalse(RolePermissions.isStaff(RolePermissions.of(0)));
        assertFalse(RolePermissions.isStaff(null));
        assertFalse(RolePermissions.isStaff(Set.of()));
        // 自定义角色仅给全员 4 点 → 仍不是员工
        assertFalse(RolePermissions.isStaff(STUDENT_KEYS));
        // 只要含一个员工级点即算员工
        assertTrue(RolePermissions.isStaff(Set.of(PermKeys.PROBLEM_CREATE)));
    }

    @Test
    void 管理员判定只看专属点() {
        assertTrue(RolePermissions.isAdmin(RolePermissions.of(100)));
        assertFalse(RolePermissions.isAdmin(RolePermissions.of(10)));
        assertFalse(RolePermissions.isAdmin(RolePermissions.of(0)));
        assertFalse(RolePermissions.isAdmin(null));
        assertTrue(RolePermissions.isAdmin(Set.of(PermKeys.ROLE_MANAGE)));
        assertFalse(RolePermissions.isAdmin(Set.of(PermKeys.USER_MANAGE,
                PermKeys.CONTEST_EDIT_ANY, PermKeys.REALNAME_REVIEW, PermKeys.PROBLEM_EDIT_CAMPUS)));
    }

    @Test
    void 单独授予改分或强制通知不会取得员工身份() {
        Set<String> expected = new java.util.LinkedHashSet<>(RolePermissions.of(10));
        expected.removeAll(STUDENT_KEYS);
        expected.removeAll(Set.of(PermKeys.RECORD_SCORE_MANAGE, PermKeys.FORCE_NOTICE_SEND));
        assertEquals(expected, RolePermissions.staffKeys());
        assertFalse(RolePermissions.isStaff(Set.of(PermKeys.RECORD_SCORE_MANAGE, PermKeys.FORCE_NOTICE_SEND)));
        assertTrue(RolePermissions.staffKeys().contains(PermKeys.PROBLEM_CREATE));
    }

    // ---------------- 阶段55：身份标识（能否看他人真名） ----------------

    @Test
    void 可看真名判定只看身份标识点() {
        // 匿名 / 无权限 / 纯学生 → 不可看
        assertFalse(RolePermissions.canSeeRealname(null));
        assertFalse(RolePermissions.canSeeRealname(Set.of()));
        assertFalse(RolePermissions.canSeeRealname(STUDENT_KEYS));
        assertFalse(RolePermissions.canSeeRealname(RolePermissions.of(0)));
        // 任一身份标识点即可看
        assertTrue(RolePermissions.canSeeRealname(Set.of(PermKeys.IDENTITY_TEACHER)));
        assertTrue(RolePermissions.canSeeRealname(Set.of(PermKeys.IDENTITY_ADMIN)));
        // 内置教师 / 管理员档天然可看（identity.teacher 在教师包，identity.admin 在管理员专属点）
        assertTrue(RolePermissions.canSeeRealname(RolePermissions.of(10)));
        assertTrue(RolePermissions.canSeeRealname(RolePermissions.of(100)));
    }

    @Test
    void 身份标识点归属正确() {
        // 教师包含 identity.teacher（故属于员工级点）；管理员专属含 identity.admin
        assertTrue(RolePermissions.of(10).contains(PermKeys.IDENTITY_TEACHER));
        assertTrue(RolePermissions.of(100).contains(PermKeys.IDENTITY_ADMIN));
        // identity.admin 是管理员专属，教师档不具备
        assertFalse(RolePermissions.of(10).contains(PermKeys.IDENTITY_ADMIN));
        // identity.teacher 属于 STAFF（教师本就在 STAFF 里，可接受）
        assertTrue(RolePermissions.staffKeys().contains(PermKeys.IDENTITY_TEACHER));
        assertFalse(RolePermissions.isStaff(RolePermissions.of(0)));
    }
}
