package com.ojtime.web.mail;

import com.ojtime.web.setting.SystemSettingService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link MailService} 配置判定 / 脱敏的纯逻辑测试（不起真实 SMTP）。
 *
 * <p>发信流程的端到端验证见回归脚本（本地 SMTP sink）；此处覆盖：
 * 未配置/不完整时的友好判定，以及授权码脱敏。</p>
 */
class MailServiceTest {

    private static MailService service(SystemSettingService s) {
        return new MailService(s);
    }

    @Test
    void 未启用时提示未启用且发信抛未配置异常() {
        SystemSettingService s = mock(SystemSettingService.class);
        when(s.isMailEnabled()).thenReturn(false);
        MailService m = service(s);

        assertFalse(m.isConfigured());
        assertTrue(m.missingReason().contains("未启用"), m.missingReason());
        assertThrows(MailNotConfiguredException.class,
                () -> m.send("a@b.com", "s", "<p>h</p>"));
    }

    @Test
    void 缺SMTP地址时提示缺地址() {
        SystemSettingService s = mock(SystemSettingService.class);
        when(s.isMailEnabled()).thenReturn(true);
        when(s.getMailHost()).thenReturn("  ");
        assertTrue(service(s).missingReason().contains("SMTP 服务器地址"));
    }

    @Test
    void 缺发件邮箱时提示缺发件邮箱() {
        SystemSettingService s = mock(SystemSettingService.class);
        when(s.isMailEnabled()).thenReturn(true);
        when(s.getMailHost()).thenReturn("smtp.qq.com");
        when(s.getMailFrom()).thenReturn("");
        assertTrue(service(s).missingReason().contains("发件邮箱"));
    }

    @Test
    void 有用户名但缺授权码时提示缺授权码() {
        SystemSettingService s = mock(SystemSettingService.class);
        when(s.isMailEnabled()).thenReturn(true);
        when(s.getMailHost()).thenReturn("smtp.qq.com");
        when(s.getMailFrom()).thenReturn("me@qq.com");
        when(s.getMailUsername()).thenReturn("me@qq.com");
        when(s.getMailPassword()).thenReturn("");
        assertTrue(service(s).missingReason().contains("授权码"));
    }

    @Test
    void 配置完整时判定为可用() {
        SystemSettingService s = mock(SystemSettingService.class);
        when(s.isMailEnabled()).thenReturn(true);
        when(s.getMailHost()).thenReturn("smtp.qq.com");
        when(s.getMailFrom()).thenReturn("me@qq.com");
        when(s.getMailUsername()).thenReturn("me@qq.com");
        when(s.getMailPassword()).thenReturn("secret-auth-code");
        MailService m = service(s);
        assertTrue(m.isConfigured());
        assertEquals("", m.missingReason());
    }

    @Test
    void 脱敏把授权码替换为掩码() {
        SystemSettingService s = mock(SystemSettingService.class);
        when(s.getMailPassword()).thenReturn("secret-auth-code");
        MailService m = service(s);
        String out = m.sanitize("Auth failed for secret-auth-code at smtp.qq.com");
        assertFalse(out.contains("secret-auth-code"));
        assertTrue(out.contains("****"));
        assertTrue(out.contains("smtp.qq.com"));
    }

    @Test
    void 脱敏对null安全() {
        SystemSettingService s = mock(SystemSettingService.class);
        assertEquals("", service(s).sanitize(null));
    }
}
