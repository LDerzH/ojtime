package com.ojtime.web.mail;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ApiResult;
import org.springframework.mail.MailException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 邮件管理接口（仅管理员）。
 *
 * <p>{@code POST /api/admin/mail/test}：向指定邮箱发一封测试邮件，用于站长配置 SMTP 后自检。
 * 失败时把 SMTP 错误摘要回给前端（便于排查），但<b>绝不泄露授权码</b>。</p>
 */
@RestController
@RequestMapping("/api/admin/mail")
public class MailController {

    /** 简单邮箱格式（与注册口径一致）。 */
    private static final Pattern EMAIL_RE = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final MailService mailService;

    public MailController(MailService mailService) {
        this.mailService = mailService;
    }

    /**
     * POST /api/admin/mail/test  body: {to}
     *
     * @return 成功 {@code {ok:true,message}}；失败 {@code 400} + 原因摘要
     */
    @PostMapping("/test")
    public ApiResult<Map<String, Object>> test(@RequestBody Map<String, String> body) {
        PermissionService.require(PermKeys.SYSTEM_SETTING, "仅管理员可发送测试邮件");
        String to = body == null ? "" : String.valueOf(body.getOrDefault("to", "")).trim();
        if (to.isEmpty()) {
            throw new IllegalArgumentException("请填写收件人邮箱");
        }
        if (!EMAIL_RE.matcher(to).matches()) {
            throw new IllegalArgumentException("邮箱格式不正确");
        }
        String subject = "【OJTime】SMTP 测试邮件";
        String html = "<div style=\"font-family:-apple-system,Segoe UI,Helvetica,Arial,sans-serif;"
                + "font-size:14px;line-height:1.7;color:#222\">"
                + "<p>这是一封来自 <b>OJTime 在线评测</b> 的测试邮件。</p>"
                + "<p>收到它说明你的 SMTP 配置（服务器 / 端口 / 授权码 / 发件人）已经生效，"
                + "「忘记密码」邮件重置功能可以正常使用。</p>"
                + "<p style=\"color:#888;font-size:12px\">若你并未在 OJTime 后台发起该测试，可忽略本邮件。</p>"
                + "</div>";
        try {
            mailService.send(to, subject, html);
        } catch (MailNotConfiguredException e) {
            throw e;   // 400，友好提示
        } catch (MailException e) {
            // 把 SMTP 错误摘要回给前端（已脱敏），便于排查
            throw new IllegalArgumentException("发送失败：" + mailService.sanitize(e.getMessage()));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ok", true);
        data.put("message", "测试邮件已发送至 " + to + "，请查收（含垃圾箱）");
        return ApiResult.ok(data);
    }
}
