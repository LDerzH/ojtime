package com.ojtime.web.auth.perm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link OwnerRegistry} 站点所有者判定测试。 */
class OwnerRegistryTest {

    @Test
    void 所有者用户名命中() {
        assertTrue(OwnerRegistry.isOwnerUsername("LDerzH"));
        // 阶段194：admin 拆分为「系统账号」，不再是 owner
        assertFalse(OwnerRegistry.isOwnerUsername("admin"));
    }

    @Test
    void 系统账号用户名命中() {
        assertTrue(OwnerRegistry.isSystemUsername("admin"));
        assertFalse(OwnerRegistry.isSystemUsername("LDerzH"));
    }

    @Test
    void 所有者判定忽略首尾空白() {
        // 阶段194：admin 是系统账号不是 owner
        assertFalse(OwnerRegistry.isOwnerUsername("  admin  "));
        assertTrue(OwnerRegistry.isOwnerUsername("\tLDerzH\n"));
        // 系统账号判定也忽略空白
        assertTrue(OwnerRegistry.isSystemUsername("  admin  "));
    }

    @Test
    void 大小写敏感避免误伤形近账号() {
        assertFalse(OwnerRegistry.isOwnerUsername("Admin"));
        assertFalse(OwnerRegistry.isOwnerUsername("ADMIN"));
        assertFalse(OwnerRegistry.isOwnerUsername("lderdzh"));
    }

    @Test
    void 普通账号与空值不为所有者() {
        assertFalse(OwnerRegistry.isOwnerUsername(null));
        assertFalse(OwnerRegistry.isOwnerUsername(""));
        assertFalse(OwnerRegistry.isOwnerUsername("root"));
        assertFalse(OwnerRegistry.isOwnerUsername("fcm"));
    }

    @Test
    void 所有者白名单仅LDerzH一人() {
        // 阶段194：owner 只有 LDerzH；admin 归为系统账号
        assertEquals(1, OwnerRegistry.ownerUsernames().size());
        assertTrue(OwnerRegistry.ownerUsernames().contains("LDerzH"));
        assertFalse(OwnerRegistry.ownerUsernames().contains("admin"));
        assertEquals(1, OwnerRegistry.systemUsernames().size());
        assertTrue(OwnerRegistry.systemUsernames().contains("admin"));
    }

    @Test
    void 所有者权限等于管理员全集() {
        assertEquals(RolePermissions.of(100), OwnerRegistry.fullPermissions());
        // 阶段49：管理员全集新增 realname.review / grade.manage → 52
        // 阶段55：新增 identity.teacher / identity.admin → 54
        // Slice0 训练：新增 plan.create / plan.view.staff → 56
        // 135 文件/图床：新增 file.upload / file.manage → 58
        // 阶段99：新增 pm.view / pm.delete / pm.restore / mute.apply / mute.lift → 61
        // 注：plan.create / plan.view.staff 已随 plan 模块移除（−2），故原值 = 63 − 2 = 61。
        // 阶段100：「便于网站管理」新增 system.backup / system.monitor → 61 + 2 = 63
        // 阶段157/163/194/206 等：新增 paste.manage / ai.manage / system.changelog /
        //   train.manage / train.view.staff / train.ai.grant / coin.batch / coin.overview /
        //   coin.manage / badge.manage / clazz.*（6）/ contest.*（2）/ training.*（3）/
        //   problem.*（5）/ record.view.staff / solution.moderate / discuss.moderate /
        //   content.moderate / banner.manage / announcement.manage / link.manage /
        //   user.view / user.role.assign / user.group / judge.rejudge /
        //   problem.submit / record.view.self / me.profile / me.files / coin.view /
        //   coin.exchange / checkin.use / realname.submit / password.change /
        //   content.report / contest.participate.student / training.learn / clazz.self
        //   → 学生档从 5 扩至 28，管理员档扩至 96
        assertEquals(96, OwnerRegistry.fullPermissions().size());
    }
}
