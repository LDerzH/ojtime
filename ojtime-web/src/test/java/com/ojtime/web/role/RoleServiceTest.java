package com.ojtime.web.role;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.perm.PermCatalog;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.record.entity.User;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RoleService} 中<b>不依赖 mapper</b> 的纯逻辑测试（通过反射调用私有方法）。
 *
 * <p>覆盖：权限点归一化（去重 + 目录顺序 + 未知拒绝）、
 * 以及所有者判定 {@code isOwnerUser}。构造器依赖全部传 null —— 被调用的私有方法不触碰它们。
 * 站点所有者判定已委派给 {@link RolePermissionResolver}，故一并注入（其 mapper 同为 null）。</p>
 */
class RoleServiceTest {

    private static final RolePermissionResolver RESOLVER =
            new RolePermissionResolver(null, null, null, new ObjectMapper());
    private static final UserRoleService USER_ROLE_SERVICE =
            new UserRoleService(null, null, null, RESOLVER, null);
    private static final RoleService SERVICE =
            new RoleService(null, null, new ObjectMapper(), RESOLVER, USER_ROLE_SERVICE, null);

    private static List<String> invokeNormalize(String method, List<String> in) {
        try {
            Method m = RoleService.class.getDeclaredMethod(method, List.class);
            m.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<String> out = (List<String>) m.invoke(SERVICE, in);
            return out;
        } catch (ReflectiveOperationException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new AssertionError(cause);
        }
    }

    @Test
    void 权限点去重() {
        List<String> out = invokeNormalize("normalizePermissions",
                Arrays.asList(PermKeys.PROBLEM_CREATE, PermKeys.PROBLEM_CREATE));
        assertEquals(List.of(PermKeys.PROBLEM_CREATE), out);
    }

    @Test
    void 权限点按目录顺序归一而非输入顺序() {
        // 输入故意逆序：tag 在 create 之后
        List<String> out = invokeNormalize("normalizePermissions",
                Arrays.asList(PermKeys.PROBLEM_TAG, PermKeys.PROBLEM_CREATE));
        assertEquals(List.of(PermKeys.PROBLEM_CREATE, PermKeys.PROBLEM_TAG), out);
        // 且整体顺序与目录一致
        int iCreate = indexInCatalog(PermKeys.PROBLEM_CREATE);
        int iTag = indexInCatalog(PermKeys.PROBLEM_TAG);
        assertTrue(iCreate < iTag);
    }

    @Test
    void 未知权限点被拒绝() {
        assertThrows(IllegalArgumentException.class,
                () -> invokeNormalize("normalizePermissions", List.of("problem.nope")));
    }

    @Test
    void null与空白项被跳过() {
        assertTrue(invokeNormalize("normalizePermissions", null).isEmpty());
        List<String> sl = new ArrayList<>();
        sl.add(null);
        sl.add("   ");
        assertTrue(invokeNormalize("normalizePermissions", sl).isEmpty());
    }

    @Test
    void 权限点首尾空白被trim() {
        List<String> out = invokeNormalize("normalizePermissions", List.of("  " + PermKeys.AI_USE + " "));
        assertEquals(List.of(PermKeys.AI_USE), out);
    }

    @Test
    void isOwnerUser按isOwner列判定() {
        User u = new User();
        u.setUsername("student1");
        u.setIsOwner(Boolean.TRUE);
        assertTrue(SERVICE.isOwnerUser(u));
    }

    @Test
    void isOwnerUser按用户名白名单兜底() {
        User byName = new User();
        byName.setUsername("LDerzH");
        byName.setIsOwner(Boolean.FALSE);
        assertTrue(SERVICE.isOwnerUser(byName));

        // 阶段194：admin 拆分为「系统账号」，不再是 owner
        User byAdmin = new User();
        byAdmin.setUsername("admin");
        assertFalse(SERVICE.isOwnerUser(byAdmin));
    }

    @Test
    void isSystemUser按用户名白名单兜底() {
        User admin = new User();
        admin.setUsername("admin");
        admin.setIsSystem(Boolean.FALSE);
        assertTrue(SERVICE.isSystemUser(admin));

        User owner = new User();
        owner.setUsername("LDerzH");
        assertFalse(SERVICE.isSystemUser(owner));
    }

    @Test
    void isProtectedUser覆盖owner和system() {
        User owner = new User();
        owner.setUsername("LDerzH");
        assertTrue(SERVICE.isProtectedUser(owner));

        User sys = new User();
        sys.setUsername("admin");
        assertTrue(SERVICE.isProtectedUser(sys));
    }

    @Test
    void 普通用户与null不是所有者() {
        User u = new User();
        u.setUsername("fcm");
        u.setIsOwner(Boolean.FALSE);
        assertFalse(SERVICE.isOwnerUser(u));
        assertFalse(SERVICE.isOwnerUser(null));
    }

    private static int indexInCatalog(String key) {
        int i = 0;
        for (String k : PermCatalog.allKeys()) {
            if (k.equals(key)) {
                return i;
            }
            i++;
        }
        return -1;
    }
}
