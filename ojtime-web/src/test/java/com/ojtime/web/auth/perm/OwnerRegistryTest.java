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
        assertEquals(com.ojtime.web.auth.perm.PermCatalog.allKeys(), OwnerRegistry.fullPermissions());
    }
}
