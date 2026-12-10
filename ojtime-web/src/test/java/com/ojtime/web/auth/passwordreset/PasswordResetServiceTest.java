package com.ojtime.web.auth.passwordreset;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.ojtime.web.auth.PasswordPolicy;
import com.ojtime.web.auth.passwordreset.mapper.PasswordResetTokenMapper;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.mail.MailNotConfiguredException;
import com.ojtime.web.mail.MailService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.OffsetDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link PasswordResetService} 单元测试（mock mapper / mail，不起真实 SMTP / DB）。
 *
 * <p>覆盖：防枚举（未知邮箱不写 token）、token 只存哈希、有效期 30 分钟、
 * 过期/已用 token 拒绝、改密后作废其它 token、限流 60 秒、未配置邮件友好报错。</p>
 */
class PasswordResetServiceTest {

    private UserMapper userMapper;
    private PasswordResetTokenMapper tokenMapper;
    private PasswordEncoder encoder;
    private MailService mailService;
    private SystemSettingService settings;
    private PasswordResetService service;

    @BeforeEach
    void setUp() {
        // 单测无 Spring 容器：手动初始化实体表信息，否则 LambdaXxxWrapper 的列解析不可用
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                PasswordResetToken.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                User.class);

        userMapper = mock(UserMapper.class);
        tokenMapper = mock(PasswordResetTokenMapper.class);
        encoder = new BCryptPasswordEncoder();
        mailService = mock(MailService.class);
        settings = mock(SystemSettingService.class);
        service = new PasswordResetService(userMapper, tokenMapper, encoder, mailService, settings);

        // 默认：邮件配置完整
        when(mailService.missingReason()).thenReturn("");
        when(settings.getSiteBaseUrl()).thenReturn("http://120.53.91.100");
    }

    private static User user(long id, String email) {
        User u = new User();
        u.setId(id);
        u.setUsername("stu" + id);
        u.setEmail(email);
        u.setStatus(0);
        return u;
    }

    // ---------------- forgot ----------------

    @Test
    void 邮件未配置时友好报错() {
        when(mailService.missingReason()).thenReturn("邮件服务未配置：缺少 SMTP 服务器地址");
        assertThrows(MailNotConfiguredException.class,
                () -> service.requestReset("a@b.com", "1.2.3.4"));
    }

    @Test
    void 邮箱不存在也返回成功且不写token不发信() {
        when(userMapper.selectOne(any())).thenReturn(null);
        Map<String, Object> r = service.requestReset("nobody@x.com", "1.2.3.4");
        assertEquals(Boolean.TRUE, r.get("ok"));
        verify(tokenMapper, never()).insert(any(PasswordResetToken.class));
        verify(mailService, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    void 邮箱存在时写哈希token并发重置邮件() {
        when(userMapper.selectOne(any())).thenReturn(user(7L, "stu@x.com"));
        service.requestReset("Stu@X.com", "1.2.3.4");

        ArgumentCaptor<PasswordResetToken> cap = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenMapper).insert(cap.capture());
        PasswordResetToken row = cap.getValue();
        assertEquals(7L, row.getUserId());
        assertEquals(64, row.getTokenHash().length());          // SHA-256 hex
        assertTrue(row.getTokenHash().matches("[0-9a-f]{64}"));
        assertEquals(Boolean.FALSE, row.getUsed());
        assertNotNull(row.getExpiresAt());
        long minutes = java.time.Duration.between(OffsetDateTime.now(), row.getExpiresAt()).toMinutes();
        assertTrue(minutes >= 28 && minutes <= 30, "有效期应约 30 分钟，实际 " + minutes);

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(mailService).send(eq("stu@x.com"), anyString(), body.capture());
        assertTrue(body.getValue().contains("/reset-password?token="));
        assertTrue(body.getValue().contains("30"));
    }

    @Test
    void 同邮箱60秒内二次请求被限流() {
        when(userMapper.selectOne(any())).thenReturn(user(7L, "stu@x.com"));
        service.requestReset("stu@x.com", "1.2.3.4");
        assertThrows(TooManyRequestsException.class,
                () -> service.requestReset("stu@x.com", "1.2.3.4"));
    }

    @Test
    void 邮箱格式非法直接400() {
        assertThrows(IllegalArgumentException.class, () -> service.requestReset("not-an-email", "1.2.3.4"));
        assertThrows(IllegalArgumentException.class, () -> service.requestReset("  ", "1.2.3.4"));
    }

    // ---------------- verify ----------------

    @Test
    void verify空token为false() {
        assertFalse(service.verifyToken(null));
        assertFalse(service.verifyToken("  "));
    }

    @Test
    void verify有效token为true_过期或已用为false() {
        when(tokenMapper.selectOne(any())).thenReturn(null);
        assertFalse(service.verifyToken("abc"));

        PasswordResetToken ok = new PasswordResetToken();
        ok.setExpiresAt(OffsetDateTime.now().plusMinutes(10));
        ok.setUsed(false);
        when(tokenMapper.selectOne(any())).thenReturn(ok);
        assertTrue(service.verifyToken("abc"));

        PasswordResetToken expired = new PasswordResetToken();
        expired.setExpiresAt(OffsetDateTime.now().minusMinutes(1));
        expired.setUsed(false);
        when(tokenMapper.selectOne(any())).thenReturn(expired);
        assertFalse(service.verifyToken("abc"));
    }

    // ---------------- reset ----------------

    @Test
    void 无效token重置失败() {
        when(tokenMapper.selectOne(any())).thenReturn(null);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.resetPassword("bad", "newpass123"));
        assertTrue(e.getMessage().contains("无效或已过期"));
    }

    @Test
    void 过期token重置失败() {
        PasswordResetToken expired = new PasswordResetToken();
        expired.setId(1L);
        expired.setUserId(7L);
        expired.setExpiresAt(OffsetDateTime.now().minusSeconds(1));
        expired.setUsed(false);
        when(tokenMapper.selectOne(any())).thenReturn(expired);
        assertThrows(IllegalArgumentException.class,
                () -> service.resetPassword("tok", "newpass123"));
    }

    @Test
    void 新密码不合规失败() {
        assertThrows(IllegalArgumentException.class,
                () -> service.resetPassword("tok", "123"));   // < 6 位
    }

    @Test
    void 重置成功_改密并消费token_并作废其它token() {
        PasswordResetToken row = new PasswordResetToken();
        row.setId(11L);
        row.setUserId(7L);
        row.setExpiresAt(OffsetDateTime.now().plusMinutes(20));
        row.setUsed(false);
        when(tokenMapper.selectOne(any())).thenReturn(row);
        User u = user(7L, "stu@x.com");
        u.setPasswordHash("old-hash");
        when(userMapper.selectById(7L)).thenReturn(u);
        when(tokenMapper.update(any(), any())).thenReturn(1);

        service.resetPassword("tok", "newpass123");

        // 密码已改（写 users 表）
        verify(userMapper).update(any(), any());
        // 消费 token + 作废其它 token
        verify(tokenMapper, times(2)).update(any(), any());
    }

    @Test
    void 消费竞争失败时抛异常() {
        PasswordResetToken row = new PasswordResetToken();
        row.setId(11L);
        row.setUserId(7L);
        row.setExpiresAt(OffsetDateTime.now().plusMinutes(20));
        row.setUsed(false);
        when(tokenMapper.selectOne(any())).thenReturn(row);
        when(userMapper.selectById(7L)).thenReturn(user(7L, "stu@x.com"));
        when(tokenMapper.update(any(), any())).thenReturn(0);   // 并发：已被他人消费
        assertThrows(IllegalArgumentException.class,
                () -> service.resetPassword("tok", "newpass123"));
    }

    // ---------------- 哈希 ----------------

    @Test
    void sha256为64位小写hex且稳定() {
        String h = PasswordResetService.sha256Hex("hello");
        assertEquals(64, h.length());
        assertEquals(h, PasswordResetService.sha256Hex("hello"));
        assertFalse(h.equals(PasswordResetService.sha256Hex("hello2")));
    }

    @Test
    void PasswordPolicy最少6位() {
        assertEquals(6, PasswordPolicy.MIN_LENGTH);
    }

    @Test
    void 重置后服务可继续处理新邮箱请求() {
        when(userMapper.selectOne(any())).thenReturn(null);
        assertNotNull(service.requestReset("z@x.com", null));
    }
}
