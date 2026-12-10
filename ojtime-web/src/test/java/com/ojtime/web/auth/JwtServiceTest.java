package com.ojtime.web.auth;

import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** {@link JwtService} JWT 签发/解析测试（无 Spring 容器，直接构造）。 */
class JwtServiceTest {

    private static final String SECRET = "0123456789abcdefghijklmnopqrstuvwxyz-32bytes-min";

    @Test
    void 签发后解析claim一致() {
        JwtService svc = new JwtService(SECRET, 7);
        CurrentUser user = new CurrentUser(11L, "LDerzH", 100, 0, Set.of("role.manage"));
        String token = svc.generate(user);
        assertNotNull(token);

        Claims claims = svc.parse(token);
        assertEquals("11", claims.getSubject());
        assertEquals("LDerzH", claims.get("username"));
        // 阶段48：档位体系废除，JWT 不再写入 permission claim（权限由服务端按 userId 实时解析角色）
        assertNull(claims.get("permission"));
        assertEquals(0, ((Number) claims.get("status")).intValue());
    }

    @Test
    void 使用不同密钥解析失败() {
        JwtService a = new JwtService(SECRET, 7);
        JwtService b = new JwtService("abcdefghijklmnopqrstuvwxyz-0123456789-otherkey!!", 7);
        String token = a.generate(new CurrentUser(1L, "u", 0, 0, null));
        assertThrows(Exception.class, () -> b.parse(token));
    }

    @Test
    void 密钥过短拒绝构造() {
        assertThrows(IllegalStateException.class, () -> new JwtService("short", 7));
    }

    @Test
    void 空密钥回退到开发密钥不报错() {
        // 未配置 secret（null / 空白）时应回退到 DEV-ONLY 密钥而不是崩
        assertNotNull(new JwtService(null, 7).generate(new CurrentUser(1L, "u", 0, 0, null)));
        assertNotNull(new JwtService("", 7).generate(new CurrentUser(1L, "u", 0, 0, null)));
    }
}
