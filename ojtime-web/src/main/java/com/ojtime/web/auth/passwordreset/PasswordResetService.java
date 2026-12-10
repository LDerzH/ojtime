package com.ojtime.web.auth.passwordreset;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ojtime.web.auth.PasswordPolicy;
import com.ojtime.web.auth.passwordreset.mapper.PasswordResetTokenMapper;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.mail.MailNotConfiguredException;
import com.ojtime.web.mail.MailService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 密码重置服务（阶段37）：忘记密码 → 邮件重置链接 → 设新密码。
 *
 * <p><b>安全要点</b></p>
 * <ul>
 *   <li><b>防用户枚举</b>：无论邮箱是否存在，{@code forgot-password} 都返回成功同一文案；
 *       仅当邮箱存在时才写 token 并发信。</li>
 *   <li><b>只存哈希</b>：库中仅存明文 token 的 SHA-256；明文只在邮件里。</li>
 *   <li><b>一次性 + 过期</b>：token 用后置 {@code used=true}（条件更新防并发复用）；
 *       有效期 30 分钟；改密成功后该用户<b>其它未用 token 一并作废</b>。</li>
 *   <li><b>限流</b>：同一邮箱 60 秒内只允许请求一次；同一邮箱每日上限
 *       {@value #DAILY_LIMIT} 次。限流按邮箱维度、与邮箱是否存在无关，避免借限流差异判断存在性。</li>
 *   <li>密码/授权码/token 均不落日志。</li>
 * </ul>
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    /** 邮箱格式（与注册口径一致）。 */
    private static final Pattern EMAIL_RE = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    /** 链接有效期：30 分钟。 */
    public static final int TTL_MINUTES = 30;

    /** 同一邮箱二次请求最小间隔（毫秒）：60 秒。 */
    private static final long THROTTLE_MS = 60_000L;

    /** 同一邮箱每日上限（封）。 */
    private static final int DAILY_LIMIT = 10;

    /** token 随机字节数（32 字节 → base64url 约 43 字符）。 */
    private static final int TOKEN_BYTES = 32;

    /** 对外统一文案（防枚举）。 */
    public static final String FORGOT_OK_MESSAGE = "如果该邮箱已注册，我们会发送一封重置密码邮件，请查收（含垃圾箱）。";

    private final UserMapper userMapper;
    private final PasswordResetTokenMapper tokenMapper;
    private final PasswordEncoder passwordEncoder;
    private final MailService mailService;
    private final SystemSettingService settings;

    private final SecureRandom random = new SecureRandom();

    /** 限流状态：email -> 计数（进程内；单实例部署足够）。 */
    private final Map<String, Throttle> throttle = new ConcurrentHashMap<>();

    public PasswordResetService(UserMapper userMapper, PasswordResetTokenMapper tokenMapper,
                                PasswordEncoder passwordEncoder, MailService mailService,
                                SystemSettingService settings) {
        this.userMapper = userMapper;
        this.tokenMapper = tokenMapper;
        this.passwordEncoder = passwordEncoder;
        this.mailService = mailService;
        this.settings = settings;
    }

    /**
     * 发起重置：生成 token、发邮件。
     *
     * @param rawEmail 用户填写的邮箱
     * @param ip       请求来源 IP（可空）
     * @return 统一成功载荷（无论邮箱是否存在）
     */
    @Transactional
    public Map<String, Object> requestReset(String rawEmail, String ip) {
        String email = normalizeEmail(rawEmail);
        if (email.isEmpty()) {
            throw new IllegalArgumentException("请输入邮箱");
        }
        if (!EMAIL_RE.matcher(email).matches()) {
            throw new IllegalArgumentException("邮箱格式不正确");
        }
        // 邮件服务必须可用：否则整条链路不可用（全局状态，不泄露单个邮箱是否存在）
        String missing = mailService.missingReason();
        if (!missing.isBlank()) {
            throw new MailNotConfiguredException(missing);
        }
        // 限流（按邮箱；先于存在性判定，防止借限流差异枚举）
        checkThrottle(email);
        recordAttempt(email);

        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .apply("lower(email) = {0}", email)
                .last("LIMIT 1"));
        // 不存在 / 已禁用：静默返回成功，不写 token、不发信
        if (user == null || (user.getStatus() != null && user.getStatus() != 0)) {
            return okPayload();
        }

        String token = generateToken();
        String tokenHash = sha256Hex(token);
        // 作废该用户此前未用的 token（同一时刻只应有一个有效链接）
        invalidateUnused(user.getId());
        PasswordResetToken row = new PasswordResetToken();
        row.setUserId(user.getId());
        row.setTokenHash(tokenHash);
        row.setExpiresAt(OffsetDateTime.now().plusMinutes(TTL_MINUTES));
        row.setUsed(false);
        row.setRequestIp(ip);
        tokenMapper.insert(row);

        String link = settings.getSiteBaseUrl() + "/reset-password?token=" + token;
        try {
            mailService.send(user.getEmail(), "【OJTime】重置你的登录密码",
                    buildResetHtml(user.getUsername(), link));
        } catch (MailException e) {
            // 发信失败不向调用方暴露（避免差异）；仅记录脱敏摘要
            log.warn("重置密码邮件发送失败: to={} err={}", user.getEmail(), mailService.sanitize(e.getMessage()));
        }
        return okPayload();
    }

    /**
     * 校验 token 是否可用（供前端重置页判断显示表单还是「链接失效」）。
     */
    public boolean verifyToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return false;
        }
        PasswordResetToken row = findUsable(rawToken);
        return row != null;
    }

    /**
     * 用 token 重置密码。
     *
     * @throws IllegalArgumentException token 无效/过期/已用 或 新密码不合规（→400）
     */
    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("链接无效或已过期");
        }
        String password = PasswordPolicy.validate(newPassword);

        PasswordResetToken row = findUsable(rawToken);
        if (row == null) {
            throw new IllegalArgumentException("链接无效或已过期");
        }
        User user = userMapper.selectById(row.getUserId());
        if (user == null) {
            throw new IllegalArgumentException("链接无效或已过期");
        }
        // 改密（BCrypt；与自助改密口径一致：清 salt、hash_type=bcrypt）
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, user.getId())
                .set(User::getPasswordHash, passwordEncoder.encode(password))
                .set(User::getHashType, "bcrypt")
                .set(User::getPasswordSalt, null));
        // 一次性消费（条件更新，防并发重复使用）
        int affected = tokenMapper.update(null, new LambdaUpdateWrapper<PasswordResetToken>()
                .eq(PasswordResetToken::getId, row.getId())
                .eq(PasswordResetToken::getUsed, false)
                .set(PasswordResetToken::getUsed, true));
        if (affected != 1) {
            throw new IllegalArgumentException("链接无效或已过期");
        }
        // 该用户其它未用 token 一并作废
        invalidateUnused(user.getId());
        log.info("密码重置成功: userId={}", user.getId());
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 统一成功载荷（防枚举：文案/结构完全一致）。 */
    private Map<String, Object> okPayload() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ok", true);
        data.put("message", FORGOT_OK_MESSAGE);
        return data;
    }

    /** 查找未使用且未过期的 token 行。 */
    private PasswordResetToken findUsable(String rawToken) {
        String hash = sha256Hex(rawToken);
        PasswordResetToken row = tokenMapper.selectOne(new LambdaQueryWrapper<PasswordResetToken>()
                .eq(PasswordResetToken::getTokenHash, hash)
                .eq(PasswordResetToken::getUsed, false)
                .last("LIMIT 1"));
        if (row == null) {
            return null;
        }
        if (row.getExpiresAt() == null || row.getExpiresAt().isBefore(OffsetDateTime.now())) {
            return null;
        }
        return row;
    }

    /** 作废某用户所有未用 token。 */
    private void invalidateUnused(Long userId) {
        tokenMapper.update(null, new LambdaUpdateWrapper<PasswordResetToken>()
                .eq(PasswordResetToken::getUserId, userId)
                .eq(PasswordResetToken::getUsed, false)
                .set(PasswordResetToken::getUsed, true));
    }

    private String generateToken() {
        byte[] buf = new byte[TOKEN_BYTES];
        random.nextBytes(buf);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }

    static String sha256Hex(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用");
        }
    }

    private static String normalizeEmail(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private void checkThrottle(String email) {
        Throttle t = throttle.get(email);
        if (t == null) {
            return;
        }
        long now = System.currentTimeMillis();
        LocalDate today = LocalDate.now();
        synchronized (t) {
            if (now - t.lastAt < THROTTLE_MS) {
                throw new TooManyRequestsException("请求过于频繁，请 60 秒后再试");
            }
            if (today.equals(t.day) && t.count >= DAILY_LIMIT) {
                throw new TooManyRequestsException("该邮箱今日发送次数已达上限，请稍后再试");
            }
        }
    }

    private void recordAttempt(String email) {
        long now = System.currentTimeMillis();
        LocalDate today = LocalDate.now();
        throttle.compute(email, (k, cur) -> {
            if (cur == null) {
                return new Throttle(now, today, 1);
            }
            synchronized (cur) {
                if (today.equals(cur.day)) {
                    cur.count += 1;
                } else {
                    cur.day = today;
                    cur.count = 1;
                }
                cur.lastAt = now;
            }
            return cur;
        });
    }

    private String buildResetHtml(String username, String link) {
        return "<div style=\"font-family:-apple-system,Segoe UI,Helvetica,Arial,sans-serif;"
                + "font-size:14px;line-height:1.8;color:#222\">"
                + "<p>" + escape(username) + "，你好：</p>"
                + "<p>我们收到了你在 <b>OJTime 在线评测</b> 重置密码的请求。"
                + "点击下面的按钮设置新密码（链接 " + TTL_MINUTES + " 分钟内有效，且只能使用一次）：</p>"
                + "<p style=\"margin:24px 0\">"
                + "<a href=\"" + escape(link) + "\" style=\"display:inline-block;padding:10px 22px;"
                + "background:#2b6cb0;color:#fff;text-decoration:none;border-radius:4px;font-weight:600\">"
                + "重置密码</a></p>"
                + "<p style=\"color:#666;font-size:13px\">若按钮无法点击，请复制以下链接到浏览器打开：<br/>"
                + "<span style=\"color:#2b6cb0;word-break:break-all\">" + escape(link) + "</span></p>"
                + "<p style=\"color:#888;font-size:12px\">如果这不是你本人的操作，请忽略本邮件，无需做任何处理，"
                + "你的密码不会改变。</p>"
                + "</div>";
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    /** 限流计数（进程内）。 */
    private static final class Throttle {
        long lastAt;
        LocalDate day;
        int count;

        Throttle(long lastAt, LocalDate day, int count) {
            this.lastAt = lastAt;
            this.day = day;
            this.count = count;
        }
    }
}
