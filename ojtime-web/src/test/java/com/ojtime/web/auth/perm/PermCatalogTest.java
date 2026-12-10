package com.ojtime.web.auth.perm;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PermCatalog} 目录完整性测试。
 *
 * <p>核心不变量：<b>{@link PermKeys} 里的每个权限点常量都必须出现在目录里</b>
 * （否则前端「角色管理」页无法勾选，权限点形同虚设），且目录内无重复 key。</p>
 */
class PermCatalogTest {

    /** 反射读出 PermKeys 的全部 public static final String 常量值。 */
    private static Set<String> permKeyValues() {
        Set<String> values = new LinkedHashSet<>();
        for (Field f : PermKeys.class.getDeclaredFields()) {
            int mod = f.getModifiers();
            if (Modifier.isStatic(mod) && Modifier.isFinal(mod)
                    && Modifier.isPublic(mod) && f.getType() == String.class) {
                try {
                    values.add((String) f.get(null));
                } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                }
            }
        }
        return values;
    }

    @Test
    void PermKeys每个常量都在目录中() {
        Set<String> missing = new LinkedHashSet<>(permKeyValues());
        missing.removeAll(PermCatalog.allKeys());
        assertTrue(missing.isEmpty(), "以下权限点未登记进 PermCatalog: " + missing);
    }

    @Test
    void 目录不含PermKeys之外的野权限点() {
        Set<String> unknown = new LinkedHashSet<>(PermCatalog.allKeys());
        unknown.removeAll(permKeyValues());
        assertTrue(unknown.isEmpty(), "目录中存在 PermKeys 未定义的权限点: " + unknown);
    }

    @Test
    void 目录数量与常量数量一致() {
        // 不变量：PermKeys 中每个常量都在目录中，且目录不含未定义权限点。
        // （数量不写死硬编码，避免每加一个权限点就要改测试导致漂移。）
        assertEquals(permKeyValues().size(), PermCatalog.allKeys().size());
    }

    @Test
    void 目录内无重复权限点() {
        List<PermCatalog.PermItem> items = new ArrayList<>();
        for (PermCatalog.PermGroup g : PermCatalog.groups()) {
            items.addAll(g.permissions());
        }
        Set<String> keys = new LinkedHashSet<>();
        for (PermCatalog.PermItem it : items) {
            assertTrue(keys.add(it.key()), "重复权限点: " + it.key());
        }
        assertEquals(items.size(), keys.size());
    }

    @Test
    void 分组非空且每组都有名有项() {
        assertFalse(PermCatalog.groups().isEmpty());
        for (PermCatalog.PermGroup g : PermCatalog.groups()) {
            assertNotNull(g.group(), "分组名不能为 null");
            assertFalse(g.group().isBlank(), "分组名不能为空");
            assertFalse(g.permissions().isEmpty(), "分组 " + g.group() + " 内权限点为空");
            for (PermCatalog.PermItem it : g.permissions()) {
                assertNotNull(it.key());
                assertFalse(it.key().isBlank());
                assertNotNull(it.label());
                assertFalse(it.label().isBlank(), it.key() + " 缺少中文名");
            }
        }
    }

    @Test
    void labelOf已知返回中文未知返回原值() {
        assertEquals("发帖 / 回复", PermCatalog.labelOf(PermKeys.DISCUSS_POST));
        assertEquals("使用 AI 答疑", PermCatalog.labelOf(PermKeys.AI_USE));
        assertEquals("教师身份", PermCatalog.labelOf(PermKeys.IDENTITY_TEACHER));
        assertEquals("管理员身份", PermCatalog.labelOf(PermKeys.IDENTITY_ADMIN));
        assertEquals("__nope__", PermCatalog.labelOf("__nope__"));
    }

    @Test
    void allKeys为只读集合() {
        assertFalse(PermCatalog.allKeys().isEmpty());
        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class,
                () -> PermCatalog.allKeys().add("x.y"));
    }
}
