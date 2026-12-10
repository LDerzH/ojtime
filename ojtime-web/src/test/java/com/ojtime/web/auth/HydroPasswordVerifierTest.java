package com.ojtime.web.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link HydroPasswordVerifier} 测试。
 *
 * <p>期望值由独立实现（Python {@code hashlib.pbkdf2_hmac('sha256', ..., 100000, 64)}）
 * 预计算，用作回归向量：</p>
 * <pre>
 *   PBKDF2WithHmacSHA256(password="test123", salt="abcdefghijklmnopqrstuvwxyz012345",
 *                        iterations=100000, dkLen=64) 的 hex 前 64 字符
 * </pre>
 */
class HydroPasswordVerifierTest {

    private static final String SALT = "abcdefghijklmnopqrstuvwxyz012345";
    private static final String HASH_64 =
            "11c9431cd584484957f84556b58b79324d9b04546445aaccc057d3bb1dbc4412";

    @Test
    void 正确密码通过校验() {
        assertTrue(HydroPasswordVerifier.verify("test123", SALT, HASH_64));
    }

    @Test
    void 错误密码不通过() {
        assertFalse(HydroPasswordVerifier.verify("test124", SALT, HASH_64));
        assertFalse(HydroPasswordVerifier.verify("TEST123", SALT, HASH_64));
    }

    @Test
    void salt不同则不通过() {
        assertFalse(HydroPasswordVerifier.verify("test123", "0123456789abcdefghijklmnopqrstuv", HASH_64));
    }

    @Test
    void 任一参数为空不通过() {
        assertFalse(HydroPasswordVerifier.verify(null, SALT, HASH_64));
        assertFalse(HydroPasswordVerifier.verify("test123", null, HASH_64));
        assertFalse(HydroPasswordVerifier.verify("test123", SALT, null));
    }

    @Test
    void hash长度非64不通过() {
        assertFalse(HydroPasswordVerifier.verify("test123", SALT, "abc"));
        assertFalse(HydroPasswordVerifier.verify("test123", SALT, HASH_64 + "00"));
    }
}
