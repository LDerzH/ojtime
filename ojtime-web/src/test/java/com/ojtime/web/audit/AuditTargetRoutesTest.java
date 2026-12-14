package com.ojtime.web.audit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@link AuditTargetRoutes} 测试（阶段91）：targetType → 站内跳转路由。
 */
class AuditTargetRoutesTest {

    @Test
    void 用户按解析出的id生成路由() {
        assertEquals("/user/11", AuditTargetRoutes.route("user", "11", null, null));
        // targetId 是用户名，但有解析出的 id → 用 id
        assertEquals("/user/11", AuditTargetRoutes.route("user", "stu01", 11L, null));
    }

    @Test
    void 用户为非数字且无解析结果则不跳转() {
        assertNull(AuditTargetRoutes.route("user", "stu01", null, null));
    }

    @Test
    void 题目用pid跳转() {
        assertEquals("/problems/1001", AuditTargetRoutes.route("problem", "1559", null, "1001"));
        assertNull(AuditTargetRoutes.route("problem", "1559", null, null));
    }

    @Test
    void 比赛与训练直接按id() {
        assertEquals("/contests/44", AuditTargetRoutes.route("contest", "44", null, null));
        assertEquals("/training/7", AuditTargetRoutes.route("training", "7", null, null));
        assertNull(AuditTargetRoutes.route("contest", null, null, null));
    }

    @Test
    void 班级跳管理页() {
        assertEquals("/admin/clazz", AuditTargetRoutes.route("clazz", "3", null, null));
    }

    @Test
    void 其余类型不跳转() {
        assertNull(AuditTargetRoutes.route("order", "12", null, null));
        assertNull(AuditTargetRoutes.route("auth", "stu01", null, null));
        assertNull(AuditTargetRoutes.route(null, "1", null, null));
        assertNull(AuditTargetRoutes.route("", "1", null, null));
    }
    @Test
    void 登录和内容审计可跳转详情() {
        assertEquals("/user/8", AuditTargetRoutes.route("auth", "stu01", 8L, null));
        assertEquals("/records/22", AuditTargetRoutes.route("record", "22", null, null));
        assertEquals("/discussions/14", AuditTargetRoutes.route("discussion", "14", null, null));
        assertEquals("/solutions/5", AuditTargetRoutes.route("solution", "5", null, null));
        assertEquals("/announcements/3", AuditTargetRoutes.route("announcement", "3", null, null));
        assertNull(AuditTargetRoutes.route("record", "未知", null, null));
    }
}
