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

    /** 学生档全员可达点（阶段206 时已扩增至 28 点：浏览 / 做题 / 个人 / 社区基础点）。 */
    private static final Set<String> STUDENT_KEYS = RolePermissions.of(0);

    @Test
    void 学生档权限点数量为28() {
        // 135：学生包新增 file.upload（全员可传图）→ 4 + 1 = 5
        // 阶段 150+：浏览/做题/个人/比赛训练班级等大量基础点下放到学生档
        //   problem.view / announcement.view / discuss.view / solution.view /
        //   ranking.view / contest.view / training.view / shop.view / settings.view /
        //   share.view / problem.submit / record.view.self / me.profile / me.files /
        //   coin.view / coin.exchange / checkin.use / realname.submit / password.change /
        //   content.report / contest.participate.student / training.learn / clazz.self
        //   → 23 个新增 + 原有 5 个 = 28
        assertEquals(28, RolePermissions.of(0).size());
        assertEquals(STUDENT_KEYS, RolePermissions.of(0));
    }

    @Test
    void 教师档权限点数量为64() {
        // 阶段55：教师包新增 identity.teacher → 35 + 1
        // Slice0 训练：teaching 包新增 plan.create / plan.view.staff → 36 + 2
        // 135：教师包新增 file.upload（教师也需传图）→ 38 + 1
        // 注：plan.create / plan.view.staff 已随 plan 模块移除（−2）→ 37
        // 阶段 150+：训练计划/班级/徽章/云剪贴板/AI管理/哇点商城等模块扩增
        //   学生档 28 + 教师专属 36 = 64
        assertEquals(64, RolePermissions.of(10).size());
    }

    @Test
    void 管理员档权限点数量为96() {
        // 阶段49：管理员专属新增 realname.review / grade.manage → 50 + 2
        // 阶段55：教师包 +1（identity.teacher）、管理员专属 +1（identity.admin）→ 52 + 2
        // Slice0 训练：教师包新增 plan.create / plan.view.staff → 54 + 2
        // 135：教师包 +1（file.upload）、管理员专属 +1（file.manage）→ 58
        // 阶段99：管理员专属 +5（pm.view / pm.delete / pm.restore / mute.apply / mute.lift）→ 61
        // 注：plan.create / plan.view.staff 已随 plan 模块移除（−2），故原值 = 63 − 2 = 61。
        // 阶段100：管理员专属 +2（system.backup / system.monitor）→ 61 + 2 = 63
        // 阶段 150+：学生档 23 个新增 + 教师/管理员专属新增
        //   （train.*3 / clazz.*6 / contest.*2 / training.*3 / problem.*5 /
        //    record.view.staff / solution.moderate / discuss.moderate /
        //    content.moderate / banner.manage / announcement.manage / link.manage /
        //    user.view / user.role.assign / user.group / judge.rejudge /
        //    paste.manage / ai.manage / system.changelog / coin.batch /
        //    coin.overview / coin.manage / badge.manage / sensitive.manage）
        //   → 管理员全集 96
        assertEquals(96, RolePermissions.of(100).size());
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
        assertEquals(28, RolePermissions.of(null).size());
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
    }

    @Test
    void 员工级权限点集合为教师包去掉学生四点() {
        Set<String> staff = RolePermissions.staffKeys();
        assertEquals(RolePermissions.of(10).size() - RolePermissions.of(0).size(), staff.size());
        assertFalse(staff.contains(PermKeys.DISCUSS_POST));
        assertTrue(staff.contains(PermKeys.PROBLEM_CREATE));
        // 教师包 − 员工包 = 学生 4 点（学生 ⊆ 教师），验证差集定义正确
        Set<String> teacherMinusStaff = new java.util.LinkedHashSet<>(RolePermissions.of(10));
        teacherMinusStaff.removeAll(staff);
        assertEquals(RolePermissions.of(0), teacherMinusStaff);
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
