package com.ojtime.web.mail;

import com.ojtime.web.setting.SystemSettingService;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * 邮件发送服务（阶段37）。
 *
 * <p>配置来源：系统设置表（{@code mail.*}，见 {@link SystemSettingService}）。<b>不硬编码</b>任何
 * SMTP 参数；每次发信按当前配置构建 {@link JavaMailSenderImpl}，并按「配置指纹」缓存复用
 * —— 配置在后台改了就自动重建（指纹变化）。</p>
 *
 * <p>支持的两种常见加密方式：</p>
 * <ul>
 *   <li>{@code mail.ssl=true}（默认，端口 465）→ 直连 SSL（SMTPS）</li>
 *   <li>{@code mail.ssl=false} 且端口 {@code 587} → STARTTLS</li>
 *   <li>其余 → 明文 SMTP（仅用于本地调试/内网 sink）</li>
 * </ul>
 *
 * <p><b>安全</b>：SMTP 授权码（{@code mail.password}）只在本类内部使用，绝不落日志/响应；
 * 异常信息对外输出前会经 {@link #sanitize(String)} 把授权码替换为 {@code ****}。</p>
 */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    private static final String REDACTED = "****";
    private static final int TIMEOUT_MS = 10_000;

    private final SystemSettingService settings;

    /** 配置指纹（不含明文回显；password 参与指纹但不外泄） */
    private volatile String cachedFingerprint;
    /** 与指纹对应的发信器 */
    private volatile JavaMailSenderImpl cachedSender;

    public MailService(SystemSettingService settings) {
        this.settings = settings;
    }

    /** 邮件功能是否已启用且配置完整（可直接发信）。 */
    public boolean isConfigured() {
        return missingReason().isBlank();
    }

    /**
     * 配置完整性检查。
     *
     * @return 空串表示配置完整；否则返回缺失说明（不含敏感值）
     */
    public String missingReason() {
        if (!settings.isMailEnabled()) {
            return "邮件服务未启用（请在后台「系统设置 → 邮件设置」开启）";
        }
        if (settings.getMailHost().isBlank()) {
            return "邮件服务未配置：缺少 SMTP 服务器地址";
        }
        if (settings.getMailFrom().isBlank()) {
            return "邮件服务未配置：缺少发件邮箱（mail.username 或 mail.from）";
        }
        if (!settings.getMailUsername().isBlank() && settings.getMailPassword().isBlank()) {
            return "邮件服务未配置：缺少 SMTP 授权码";
        }
        return "";
    }

    /**
     * 发送 HTML 邮件。
     *
     * @param to      收件人（单个邮箱）
     * @param subject 主题
     * @param html    正文（HTML）
     * @throws MailNotConfiguredException 未启用/配置不完整
     * @throws org.springframework.mail.MailException 发送失败（底层 SMTP 异常）
     */
    public void send(String to, String subject, String html) {
        String missing = missingReason();
        if (!missing.isBlank()) {
            throw new MailNotConfiguredException(missing);
        }
        JavaMailSenderImpl sender = sender();
        String from = settings.getMailFrom();
        String fromName = settings.getMailFromName();
        try {
            MimeMessage msg = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(msg, false, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(from, fromName, StandardCharsets.UTF_8.name()));
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(html, true);
            sender.send(msg);
            // 只记收件人，不记正文/授权码
            log.info("邮件已发送: to={} subject={}", to, subject);
        } catch (MailNotConfiguredException e) {
            throw e;
        } catch (Exception e) {
            throw new org.springframework.mail.MailSendException(
                    "邮件发送失败: " + sanitize(e.getMessage()), e);
        }
    }

    /** 把消息中的授权码替换为掩码，避免错误信息泄露敏感值。 */
    public String sanitize(String msg) {
        if (msg == null) {
            return "";
        }
        String pwd = settings.getMailPassword();
        if (pwd != null && !pwd.isBlank()) {
            msg = msg.replace(pwd, REDACTED);
        }
        return msg.length() > 500 ? msg.substring(0, 500) : msg;
    }

    // ------------------------------------------------------------------
    // 内部：按配置指纹构建/复用发信器
    // ------------------------------------------------------------------

    private JavaMailSenderImpl sender() {
        String host = settings.getMailHost();
        int port = settings.getMailPort();
        String username = settings.getMailUsername();
        String password = settings.getMailPassword();
        boolean ssl = settings.isMailSsl();
        String fingerprint = host + '|' + port + '|' + username + '|' + ssl + '|' + password;
        JavaMailSenderImpl sender = cachedSender;
        if (sender == null || !fingerprint.equals(cachedFingerprint)) {
            synchronized (this) {
                if (cachedSender == null || !fingerprint.equals(cachedFingerprint)) {
                    cachedSender = build(host, port, username, password, ssl);
                    cachedFingerprint = fingerprint;
                }
                sender = cachedSender;
            }
        }
        return sender;
    }

    private JavaMailSenderImpl build(String host, int port, String username, String password, boolean ssl) {
        JavaMailSenderImpl s = new JavaMailSenderImpl();
        s.setHost(host);
        s.setPort(port);
        s.setDefaultEncoding(StandardCharsets.UTF_8.name());
        if (!username.isBlank()) {
            s.setUsername(username);
            s.setPassword(password);
        }
        Properties p = s.getJavaMailProperties();
        p.put("mail.transport.protocol", "smtp");
        p.put("mail.smtp.auth", username.isBlank() ? "false" : "true");
        p.put("mail.smtp.connectiontimeout", String.valueOf(TIMEOUT_MS));
        p.put("mail.smtp.timeout", String.valueOf(TIMEOUT_MS));
        p.put("mail.smtp.writetimeout", String.valueOf(TIMEOUT_MS));
        if (ssl) {
            p.put("mail.smtp.ssl.enable", "true");
            p.put("mail.smtp.ssl.checkserveridentity", "false");
        } else if (port == 587) {
            p.put("mail.smtp.starttls.enable", "true");
            p.put("mail.smtp.starttls.required", "true");
        }
        return s;
    }
}
