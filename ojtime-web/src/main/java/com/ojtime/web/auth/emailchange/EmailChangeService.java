package com.ojtime.web.auth.emailchange;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ojtime.web.audit.AuditService;
import com.ojtime.web.auth.AccountValidator;
import com.ojtime.web.auth.AuthService;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.UnauthorizedException;
import com.ojtime.web.auth.dto.EmailChangeRequest;
import com.ojtime.web.auth.emailchange.mapper.EmailChangeTokenMapper;
import com.ojtime.web.mail.MailNotConfiguredException;
import com.ojtime.web.mail.MailService;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 邮箱换绑服务（151）：登录用户申请改邮箱 → 验证邮件发到<b>新邮箱</b> → 点链接完成换绑。
 *
 * <p><b>安全要点（对齐 {@code PasswordResetService}）</b></p>
 * <ul>
 *   <li><b>二次确认</b>：申请时需校验当前密码，防他人持 token 代操作。</li>
 *   <li><b>只存哈希</b>：库中仅存明文 token 的 SHA-256；明文只在邮件里。</li>
 *   <li><b>一次性 + 过期</b>：30 分钟有效；用后条件更新置 {@code used=true}（防并发复用）；
 *       换绑成功后该用户其它未用 token 一并作废。</li>
 *   <li><b>换绑前再校验占用</b>：点链接时重新确认新邮箱未被他人抢注。</li>
 *   <li>密码 / token 明文均不落日志、不写审计。</li>
 * </ul>
 */
@Service
public class EmailChangeService {

    private static final Logger log = LoggerFactory.getLogger(EmailChangeService.class);

    /** 链接有效期：30 分钟。 */
    public static final int TTL_MINUTES = 30;

    /** token 随机字节数（32 字节 → base64url 约 43 字符）。 */
    private static final int TOKEN_BYTES = 32;

    private final UserMapper userMapper;
    private final EmailChangeTokenMapper tokenMapper;
    private final AuthService authService;
    private final MailService mailService;
    private final SystemSettingService settings;
    private final AuditService auditService;

    private final SecureRandom random = new SecureRandom();

    public EmailChangeService(UserMapper userMapper, EmailChangeTokenMapper tokenMapper,
                              AuthService authService, MailService mailService,
                              SystemSettingService settings, AuditService auditService) {
        this.userMapper = userMapper;
        this.tokenMapper = tokenMapper;
        this.authService = authService;
        this.mailService = mailService;
        this.settings = settings;
        this.auditService = auditService;
    }

    /**
     * 申请换绑邮箱：校验密码 + 邮箱格式 + 唯一性 → 生成 token → 发验证邮件到新邮箱。
     *
     * @param req 新邮箱 + 当前密码
     * @param ip  请求来源 IP（可空）
     * @return {@code {ok, message}}
     * @throws IllegalArgumentException 密码错误 / 格式错 / 与当前相同 / 已被占用（→400）
     * @throws MailNotConfiguredException 邮件服务未配置（→400）
     */
    @Transactional
    public Map<String, Object> requestChange(EmailChangeRequest req, String ip) {
        CurrentUser cu = AuthUtils.requireUser();
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        User user = userMapper.selectById(cu.id());
        if (user == null) {
            throw new UnauthorizedException("用户不存在");
        }
        String password = req.getPassword() == null ? "" : req.getPassword();
        if (!authService.verifyPassword(user, password)) {
            throw new IllegalArgumentException("当前密码不正确");
        }
        // 邮箱格式（与注册/密码找回同口径：trim + 小写）
        String newEmail = AccountValidator.validateEmail(req.getNewEmail());
        String current = AccountValidator.normalizeEmail(user.getEmail());
        if (newEmail.equals(current)) {
            throw new IllegalArgumentException("新邮箱与当前邮箱相同");
        }
        // 唯一性（大小写不敏感）
        if (userMapper.countByEmailIgnoreCase(newEmail) > 0) {
            throw new IllegalArgumentException("该邮箱已被其他账号使用");
        }
        // 邮件服务必须可用，否则无法完成验证
        String missing = mailService.missingReason();
        if (!missing.isBlank()) {
            throw new MailNotConfiguredException(missing);
        }

        String token = generateToken();
        String tokenHash = sha256Hex(token);
        // 作废该用户此前未用的换绑 token（同一时刻只保留一个有效链接）
        invalidateUnused(user.getId());
        EmailChangeToken row = new EmailChangeToken();
        row.setUserId(user.getId());
        row.setNewEmail(newEmail);
        row.setTokenHash(tokenHash);
        row.setExpiresAt(OffsetDateTime.now().plusMinutes(TTL_MINUTES));
        row.setUsed(false);
        row.setRequestIp(ip);
        tokenMapper.insert(row);

        String link = settings.getSiteBaseUrl() + "/verify-email?token=" + token;
        try {
            mailService.send(newEmail, "【OJTime】确认修改邮箱",
                    buildHtml(user.getUsername(), link));
        } catch (MailException e) {
            // 发信失败不向调用方抛错（token 已入库，用户可重试）；只记脱敏摘要
            log.warn("换绑邮箱邮件发送失败: to={} err={}", newEmail, mailService.sanitize(e.getMessage()));
        }
        audit("auth.email.change.request", user.getId(), user.getUsername(), true, null, ip);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ok", true);
        data.put("message", "验证邮件已发送到新邮箱，请于 " + TTL_MINUTES + " 分钟内点击链接完成修改");
        return data;
    }

    /**
     * 校验 token 并完成换绑（公开；用户可能在不同设备/未登录时点链接）。
     *
     * @param rawToken 邮件链接里的明文 token
     * @return {@code {ok, message, email}}
     * @throws IllegalArgumentException token 无效 / 已使用 / 已过期 / 新邮箱已被占用（→400）
     */
    @Transactional
    public Map<String, Object> verifyAndApply(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("验证链接无效或已过期");
        }
        String hash = sha256Hex(rawToken);
        EmailChangeToken row = tokenMapper.selectOne(new LambdaQueryWrapper<EmailChangeToken>()
                .eq(EmailChangeToken::getTokenHash, hash)
                .last("LIMIT 1"));
        if (row == null) {
            throw new IllegalArgumentException("验证链接无效");
        }
        if (Boolean.TRUE.equals(row.getUsed())) {
            throw new IllegalArgumentException("该验证链接已被使用");
        }
        if (row.getExpiresAt() == null || row.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new IllegalArgumentException("验证链接已过期，请重新申请修改邮箱");
        }
        // 再次校验占用（防 30 分钟内被他人抢注）
        if (userMapper.countByEmailIgnoreCase(row.getNewEmail()) > 0) {
            throw new IllegalArgumentException("该邮箱已被其他账号使用");
        }
        User user = userMapper.selectById(row.getUserId());
        if (user == null) {
            throw new IllegalArgumentException("账号不存在或已注销");
        }
        // 更新邮箱（大小写不敏感唯一性已确认）
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, user.getId())
                .set(User::getEmail, row.getNewEmail()));
        // 一次性消费（条件更新，防并发重复使用）
        int affected = tokenMapper.update(null, new LambdaUpdateWrapper<EmailChangeToken>()
                .eq(EmailChangeToken::getId, row.getId())
                .eq(EmailChangeToken::getUsed, false)
                .set(EmailChangeToken::getUsed, true));
        if (affected != 1) {
            throw new IllegalArgumentException("该验证链接已被使用");
        }
        // 该用户其它未用 token 一并作废
        invalidateUnused(user.getId());
        audit("auth.email.change.confirm", user.getId(), user.getUsername(), true, null, null);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ok", true);
        data.put("message", "邮箱修改成功");
        data.put("email", row.getNewEmail());
        return data;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /** 作废某用户所有未用换绑 token。 */
    private void invalidateUnused(Long userId) {
        tokenMapper.update(null, new LambdaUpdateWrapper<EmailChangeToken>()
                .eq(EmailChangeToken::getUserId, userId)
                .eq(EmailChangeToken::getUsed, false)
                .set(EmailChangeToken::getUsed, true));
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

    private String buildHtml(String username, String link) {
        return "<div style=\"font-family:-apple-system,Segoe UI,Helvetica,Arial,sans-serif;"
                + "font-size:14px;line-height:1.8;color:#222\">"
                + "<p>" + escape(username) + "，你好：</p>"
                + "<p>我们收到了你在 <b>OJTime 在线评测</b> 修改邮箱的请求。"
                + "点击下面的按钮确认改用此邮箱（链接 " + TTL_MINUTES + " 分钟内有效，且只能使用一次）：</p>"
                + "<p style=\"margin:24px 0\">"
                + "<a href=\"" + escape(link) + "\" style=\"display:inline-block;padding:10px 22px;"
                + "background:#2b6cb0;color:#fff;text-decoration:none;border-radius:4px;font-weight:600\">"
                + "确认修改邮箱</a></p>"
                + "<p style=\"color:#666;font-size:13px\">若按钮无法点击，请复制以下链接到浏览器打开：<br/>"
                + "<span style=\"color:#2b6cb0;word-break:break-all\">" + escape(link) + "</span></p>"
                + "<p style=\"color:#888;font-size:12px\">如果这不是你本人的操作，请忽略本邮件，"
                + "你的邮箱不会改变。</p>"
                + "</div>";
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    /** 记录邮箱换绑审计事件（不含密码 / token 明文）。 */
    private void audit(String action, Long actorId, String actorName, boolean success, String detail, String ip) {
        try {
            com.ojtime.web.audit.entity.AuditLog e = new com.ojtime.web.audit.entity.AuditLog();
            e.setActorId(actorId);
            e.setActorName(actorName);
            e.setAction(action);
            e.setTargetType("auth");
            e.setTargetId(actorName);
            e.setTargetName(actorName);
            e.setSuccess(success);
            e.setDetail(detail);
            e.setIp(ip);
            auditService.record(e);
        } catch (Exception ex) {
            log.warn("邮箱换绑审计记录失败（不影响主流程）: action={} err={}", action, ex.toString());
        }
    }
}
