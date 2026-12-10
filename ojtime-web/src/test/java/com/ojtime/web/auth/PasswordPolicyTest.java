package com.ojtime.web.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** {@link PasswordPolicy} 密码规则测试。 */
class PasswordPolicyTest {

    @Test
    void 最小长度为6() {
        assertEquals(6, PasswordPolicy.MIN_LENGTH);
    }

    @Test
    void 合规密码原样返回不做trim() {
        assertEquals("123456", PasswordPolicy.validate("123456"));
        // 前后空格也是密码的一部分，不 trim
        assertEquals(" 12345 ", PasswordPolicy.validate(" 12345 "));
    }

    @Test
    void 过短密码报错() {
        assertThrows(IllegalArgumentException.class, () -> PasswordPolicy.validate("12345"));
        assertThrows(IllegalArgumentException.class, () -> PasswordPolicy.validate(""));
    }

    @Test
    void null密码报错() {
        assertThrows(IllegalArgumentException.class, () -> PasswordPolicy.validate(null));
    }

    @Test
    void 仅空格不足以凑够长度() {
        // 5 个空格 + 1 字符 = 6 位，属合法（不 trim 的语义）
        assertEquals("  abcd", PasswordPolicy.validate("  abcd"));
        assertThrows(IllegalArgumentException.class, () -> PasswordPolicy.validate("     "));
    }
}
