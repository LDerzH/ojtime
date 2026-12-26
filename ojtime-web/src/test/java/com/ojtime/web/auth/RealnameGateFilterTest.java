package com.ojtime.web.auth;

import com.ojtime.web.realname.RealnameStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RealnameGateFilter} 白名单判定单测（纯函数，不连库）。
 *
 * <p>覆盖未提交 / 待审 / 已通过 / 已拒绝 四态的路径放行与拦截。</p>
 */
class RealnameGateFilterTest {

    private static final int UNSUBMITTED = RealnameStatus.UNSUBMITTED;
    private static final int PENDING = RealnameStatus.PENDING;
    private static final int APPROVED = RealnameStatus.APPROVED;
    private static final int REJECTED = RealnameStatus.REJECTED;

    private static boolean get(int status, String path) {
        return RealnameGateFilter.isAllowed(status, "GET", path);
    }

    private static boolean post(int status, String path) {
        return RealnameGateFilter.isAllowed(status, "POST", path);
    }

    // ---------------- 非 API / 预检 ----------------

    @Test
    void 非api路径一律放行() {
        assertTrue(get(UNSUBMITTED, "/"));
        assertTrue(get(UNSUBMITTED, "/index.html"));
        assertTrue(get(UNSUBMITTED, "/error"));
        assertTrue(get(PENDING, "/assets/app.js"));
    }

    @Test
    void options预检放行() {
        assertTrue(RealnameGateFilter.isAllowed(UNSUBMITTED, "OPTIONS", "/api/contests"));
    }

    // ---------------- 未提交 / 已拒绝 ----------------

    @Test
    void 未提交_放行基础白名单() {
        assertTrue(post(UNSUBMITTED, "/api/auth/login"));
        assertTrue(get(UNSUBMITTED, "/api/auth/me"));
        assertTrue(get(UNSUBMITTED, "/api/realname/me"));
        assertTrue(post(UNSUBMITTED, "/api/realname/submit"));
        assertTrue(get(UNSUBMITTED, "/api/settings"));
        assertTrue(get(UNSUBMITTED, "/api/status"));
        assertTrue(get(UNSUBMITTED, "/api/grades"));
    }

    @Test
    void 实名申请可以读取校区选项() {
        assertTrue(get(UNSUBMITTED, "/api/campuses"));
        assertTrue(get(REJECTED, "/api/campuses"));
        assertTrue(get(PENDING, "/api/campuses"));
        assertFalse(post(UNSUBMITTED, "/api/campuses"));
        assertFalse(get(UNSUBMITTED, "/api/admin/campuses"));
    }

    @Test
    void 未提交_拦截其他() {
        assertFalse(get(UNSUBMITTED, "/api/problems"));
        assertFalse(get(UNSUBMITTED, "/api/records"));
        assertFalse(get(UNSUBMITTED, "/api/announcements"));
        assertFalse(get(UNSUBMITTED, "/api/contests"));
        assertFalse(get(UNSUBMITTED, "/api/discussions"));
        assertFalse(get(UNSUBMITTED, "/api/admin/users"));
        // 未实名不能自测运行
        assertFalse(post(UNSUBMITTED, "/api/problems/1000/run"));
    }

    @Test
    void 已拒绝_与未提交一致() {
        assertTrue(get(REJECTED, "/api/realname/me"));
        assertFalse(get(REJECTED, "/api/problems"));
        assertFalse(get(REJECTED, "/api/records"));
    }

    // ---------------- 待审核 ----------------

    @Test
    void 待审_放行题目与记录与公告() {
        assertTrue(get(PENDING, "/api/problems"));
        assertTrue(get(PENDING, "/api/problems/123"));
        assertTrue(get(PENDING, "/api/tags"));
        assertTrue(post(PENDING, "/api/records"));
        assertTrue(get(PENDING, "/api/records/5"));
        // 自测运行与提交同门槛（待审可自测）
        assertTrue(post(PENDING, "/api/problems/1000/run"));
        assertTrue(get(PENDING, "/api/announcements"));
        assertTrue(get(PENDING, "/api/announcements/2"));
        // 基础白名单仍放行
        assertTrue(get(PENDING, "/api/grades"));
    }

    @Test
    void 待审_拦截其余模块() {
        assertFalse(get(PENDING, "/api/contests"));
        assertFalse(get(PENDING, "/api/trainings"));
        assertFalse(get(PENDING, "/api/discussions"));
        assertFalse(get(PENDING, "/api/solutions"));
        assertFalse(get(PENDING, "/api/messages/threads"));
        assertFalse(post(PENDING, "/api/ai/chat"));
        assertFalse(get(PENDING, "/api/coin/me"));
        assertFalse(get(PENDING, "/api/shop/goods"));
        assertFalse(post(PENDING, "/api/checkin"));
        assertFalse(get(PENDING, "/api/badges"));
        // 题目「发起创建」等非 GET 不放行
        assertFalse(post(PENDING, "/api/problems"));
    }

    // ---------------- 已通过 ----------------

    @Test
    void 已通过_全放行() {
        assertTrue(get(APPROVED, "/api/contests"));
        assertTrue(post(APPROVED, "/api/discussions"));
        assertTrue(get(APPROVED, "/api/admin/users"));
        assertTrue(get(APPROVED, "/api/coin/me"));
    }

    // ---------------- 前缀边界 ----------------

    @Test
    void 前缀白名单不误命中相似路径() {
        // /api/settingsX 不应被 /api/settings 前缀命中
        assertFalse(get(UNSUBMITTED, "/api/settingsX"));
        assertFalse(get(UNSUBMITTED, "/api/statusX"));
        assertFalse(get(UNSUBMITTED, "/api/authX"));
    }
}
