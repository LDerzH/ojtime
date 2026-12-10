package com.ojtime.web.realname;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RealnameStatus} 纯逻辑测试（阶段49）。
 */
class RealnameStatusTest {

    @Test
    void 状态中文名() {
        assertEquals("未提交", RealnameStatus.labelOf(RealnameStatus.UNSUBMITTED));
        assertEquals("待审核", RealnameStatus.labelOf(RealnameStatus.PENDING));
        assertEquals("已通过", RealnameStatus.labelOf(RealnameStatus.APPROVED));
        assertEquals("已拒绝", RealnameStatus.labelOf(RealnameStatus.REJECTED));
        assertEquals("未知", RealnameStatus.labelOf(99));
    }

    @Test
    void 状态到角色绑定键() {
        // 未提交 / 已拒绝 → 未实名组
        assertEquals(RealnameSettings.KEY_UNVERIFIED,
                RealnameStatus.settingKeyOf(RealnameStatus.UNSUBMITTED));
        assertEquals(RealnameSettings.KEY_UNVERIFIED,
                RealnameStatus.settingKeyOf(RealnameStatus.REJECTED));
        // 待审核 → 待审组
        assertEquals(RealnameSettings.KEY_PENDING,
                RealnameStatus.settingKeyOf(RealnameStatus.PENDING));
        // 已通过 → 通过组
        assertEquals(RealnameSettings.KEY_APPROVED,
                RealnameStatus.settingKeyOf(RealnameStatus.APPROVED));
    }

    @Test
    void 状态合法性与常量值() {
        assertEquals(0, RealnameStatus.UNSUBMITTED);
        assertEquals(1, RealnameStatus.PENDING);
        assertEquals(2, RealnameStatus.APPROVED);
        assertEquals(3, RealnameStatus.REJECTED);
        assertTrue(RealnameStatus.isValid(0));
        assertTrue(RealnameStatus.isValid(3));
        assertFalse(RealnameStatus.isValid(-1));
        assertFalse(RealnameStatus.isValid(4));
    }

    @Test
    void 设置键常量为契约() {
        assertEquals("realname.role.unverified", RealnameSettings.KEY_UNVERIFIED);
        assertEquals("realname.role.pending", RealnameSettings.KEY_PENDING);
        assertEquals("realname.role.approved", RealnameSettings.KEY_APPROVED);
    }
}
