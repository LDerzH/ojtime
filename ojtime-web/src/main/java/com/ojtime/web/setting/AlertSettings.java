package com.ojtime.web.setting;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.mail.MailNotConfiguredException;
import com.ojtime.web.mail.MailService;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 健康监控告警配置（{@code alert.*}，自 {@link SystemSettingService} 抽出）。
 *
 * <p>由宿主机运维脚本 {@code ojtime-healthcheck} / {@code ojtime-alert} 直接读取数据库
 * {@code system_setting} 表生效；后台「系统设置 → 健康告警」修改后下一次每分钟探测即生效。
 * 邮件复用 {@code mail.*} 的 SMTP 配置；微信通道支持企业微信群机器人 / Server酱 / PushPlus。</p>
 *
 * <p><b>敏感项</b>：{@code alert.wecom.webhook}、{@code alert.serverchan.key}、
 * {@code alert.pushplus.token} 属私有配置，管理端回显只给掩码；保存时空/仅掩码 = 保留原值，
 * 传入 {@link #CLEAR_SENTINEL} = 清空。真实值绝不落日志/响应。</p>
 */
@Service
public class AlertSettings {

    /** 保存掩码字段时表示「清除已保存的值」。 */
    public static final String CLEAR_SENTINEL = "__OJ_CLEAR__";

    /** 需掩码回显的告警敏感键。 */
    public static final Set<String> MASKED_KEYS = Set.of(
            "alert.wecom.webhook", "alert.serverchan.key", "alert.pushplus.token");

    /** 告警整型参数可接受范围（越界截取）。 */
    public static final Map<String, long[]> RANGES = Map.of(
            "alert.cooldownSec", new long[]{60L, 86_400L},
            "alert.restartThreshold", new long[]{1L, 20L},
            "alert.restartWindowSec", new long[]{60L, 86_400L});

    /** 收件人邮箱格式（与注册/测试邮件口径一致）。 */
    private static final Pattern EMAIL_RE = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private static final int HTTP_TIMEOUT_SEC = 8;
    private static final int MAX_DETAIL = 200;

    private final SystemSettingMapper settingMapper;
    /**
     * 延迟获取 MailService：MailService 反向依赖 SystemSettingService（本类被其注入），
     * 构造期直接注入会形成循环依赖；测试告警时才真正取用。
     */
    private final ObjectProvider<MailService> mailServices;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(HTTP_TIMEOUT_SEC))
            .build();

    public AlertSettings(SystemSettingMapper settingMapper, ObjectProvider<MailService> mailServices, ObjectMapper json) {
        this.settingMapper = settingMapper;
        this.mailServices = mailServices;
        this.json = json;
    }

    public boolean isMaskedKey(String key) {
        return MASKED_KEYS.contains(key);
    }

    /** 告警总开关（默认开启）。 */
    public boolean isEnabled() {
        return SettingDefaults.parseBool(resolve("alert.enabled"), true);
    }

    /** 邮件告警开关（默认开启；同时受总开关约束）。 */
    public boolean isEmailEnabled() {
        return isEnabled() && SettingDefaults.parseBool(resolve("alert.email.enabled"), true);
    }

    /** 告警邮件收件人（逗号分隔；空 = 发给站点发件邮箱）。 */
    public String emailTo() {
        return trim(resolve("alert.email.to"));
    }

    public String wecomWebhook() {
        return trim(resolve("alert.wecom.webhook"));
    }

    public String serverchanKey() {
        return trim(resolve("alert.serverchan.key"));
    }

    public String pushplusToken() {
        return trim(resolve("alert.pushplus.token"));
    }

    /** 同一故障重复提醒冷却（秒），默认 1800。 */
    public long cooldownSec() {
        return number("alert.cooldownSec", 1800L);
    }

    /** 反复重启告警阈值（次），默认 3。 */
    public long restartThreshold() {
        return number("alert.restartThreshold", 3L);
    }

    /** 反复重启统计窗口（秒），默认 600。 */
    public long restartWindowSec() {
        return number("alert.restartWindowSec", 600L);
    }

    /**
     * 解析并校验告警收件人（逗号/分号分隔）。空串返回空列表；格式非法抛 IllegalArgumentException。
     */
    public static List<String> parseRecipients(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String part : raw.split("[,，;；\\s]+")) {
            String t = part.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (!EMAIL_RE.matcher(t).matches()) {
                throw new IllegalArgumentException("告警收件人邮箱格式不正确: " + t);
            }
            out.add(t);
        }
        return out;
    }

    /** 实际收件人：优先 alert.email.to，留空回退站点发件邮箱 mail.from。 */
    private List<String> effectiveRecipients() {
        String raw = emailTo();
        if (!raw.isBlank()) {
            return parseRecipients(raw);
        }
        String from = SettingDefaults.trimToEmpty(resolve("mail.from"));
        if (from.isEmpty()) {
            from = SettingDefaults.trimToEmpty(resolve("mail.username"));
        }
        return from.isEmpty() ? List.of() : List.of(from);
    }

    /**
     * 发送测试告警（仅管理员；使用当前已保存的配置）。逐通道返回结果，失败细节已脱敏。
     */
    public Map<String, Object> test() {
        PermissionService.require(PermKeys.SYSTEM_SETTING, "仅管理员可测试健康告警");
        List<Map<String, Object>> channels = new ArrayList<>();
        String title = "【OJTime 测试】健康告警通道测试";
        String text = "这是一条 OJTime 健康监控告警测试消息，收到说明该告警通道配置正确。";
        String html = "<div style=\"font-family:-apple-system,'Segoe UI','Microsoft YaHei',sans-serif;font-size:14px;line-height:1.7\">"
                + "<h3 style=\"margin:0 0 10px\">" + title + "</h3><p>" + text + "</p>"
                + "<p style=\"color:#888;font-size:12px\">若你并未在 OJTime 后台发起该测试，可忽略本消息。</p></div>";

        if (!isEnabled()) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", false);
            out.put("message", "健康告警总开关当前关闭，未发送任何测试消息");
            out.put("channels", channels);
            return out;
        }

        if (isEmailEnabled()) {
            channels.add(testEmail(title, html));
        }
        String wecom = wecomWebhook();
        if (!wecom.isBlank()) {
            channels.add(testWecom(wecom, title, text));
        }
        String sckey = serverchanKey();
        if (!sckey.isBlank()) {
            channels.add(testServerchan(sckey, title, text));
        }
        String pptoken = pushplusToken();
        if (!pptoken.isBlank()) {
            channels.add(testPushplus(pptoken, title, text));
        }

        boolean anyOk = false;
        boolean anyFail = false;
        for (Map<String, Object> c : channels) {
            if (Boolean.TRUE.equals(c.get("ok"))) {
                anyOk = true;
            } else {
                anyFail = true;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", anyOk && !anyFail);
        out.put("channels", channels);
        if (channels.isEmpty()) {
            out.put("message", "尚未启用任何告警通道（请开启邮件告警或填写微信推送配置）");
        } else if (anyOk && !anyFail) {
            out.put("message", "测试消息已全部发送成功");
        } else if (anyOk) {
            out.put("message", "部分通道发送失败，详见下方结果");
        } else {
            out.put("message", "测试消息发送失败，详见下方原因");
        }
        return out;
    }

    private Map<String, Object> testEmail(String title, String html) {
        List<String> tos = effectiveRecipients();
        if (tos.isEmpty()) {
            return channel("邮件", false, "未填写收件人，且站点发件邮箱为空");
        }
        MailService mailService = mailServices.getObject();
        if (!mailService.isConfigured()) {
            return channel("邮件", false, mailService.missingReason());
        }
        List<String> sent = new ArrayList<>();
        for (String to : tos) {
            try {
                mailService.send(to, title, html);
                sent.add(to);
            } catch (MailNotConfiguredException e) {
                return channel("邮件", false, e.getMessage());
            } catch (MailException e) {
                return channel("邮件", false, "发送失败：" + mailService.sanitize(e.getMessage()));
            } catch (RuntimeException e) {
                return channel("邮件", false, "发送失败：" + mailService.sanitize(String.valueOf(e.getMessage())));
            }
        }
        return channel("邮件", true, "已发送至 " + String.join("、", sent));
    }

    private Map<String, Object> testWecom(String webhook, String title, String text) {
        try {
            String content = "### " + title + "\n> " + text;
            if (content.length() > 1000) {
                content = content.substring(0, 1000) + "…";
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("msgtype", "markdown");
            body.put("markdown", Map.of("content", content));
            HttpResult r = postJson(webhook, json.writeValueAsString(body));
            JsonNode node = json.readTree(r.body);
            if (node.path("errcode").asInt(-1) == 0) {
                return channel("企业微信", true, "测试消息已发送到群机器人");
            }
            String msg = "errcode=" + node.path("errcode").asText() + " " + node.path("errmsg").asText();
            return channel("企业微信", false, redact(msg, webhook));
        } catch (Exception e) {
            return channel("企业微信", false, redact(typeMsg(e), webhook));
        }
    }

    private Map<String, Object> testServerchan(String key, String title, String text) {
        try {
            String url = "https://sctapi.ftqq.com/" + URLEncoder.encode(key, StandardCharsets.UTF_8) + ".send";
            String shortTitle = title.length() > 32 ? title.substring(0, 32) : title;
            String form = "title=" + URLEncoder.encode(shortTitle, StandardCharsets.UTF_8)
                    + "&desp=" + URLEncoder.encode(text, StandardCharsets.UTF_8);
            HttpResult r = postForm(url, form);
            JsonNode node = json.readTree(r.body);
            if (node.path("code").asInt(-1) == 0) {
                return channel("Server酱", true, "测试消息已推送");
            }
            String msg = "code=" + node.path("code").asText() + " " + node.path("message").asText();
            return channel("Server酱", false, redact(msg, key));
        } catch (Exception e) {
            return channel("Server酱", false, redact(typeMsg(e), key));
        }
    }

    private Map<String, Object> testPushplus(String token, String title, String text) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("token", token);
            body.put("title", title);
            body.put("content", text);
            body.put("template", "markdown");
            HttpResult r = postJson("https://www.pushplus.plus/send", json.writeValueAsString(body));
            JsonNode node = json.readTree(r.body);
            if (node.path("code").asInt(-1) == 200) {
                return channel("PushPlus", true, "测试消息已推送");
            }
            String msg = "code=" + node.path("code").asText() + " " + node.path("msg").asText();
            return channel("PushPlus", false, redact(msg, token));
        } catch (Exception e) {
            return channel("PushPlus", false, redact(typeMsg(e), token));
        }
    }

    private HttpResult postJson(String url, String body) throws Exception {
        return post(url, body, "application/json; charset=utf-8");
    }

    private HttpResult postForm(String url, String body) throws Exception {
        return post(url, body, "application/x-www-form-urlencoded; charset=utf-8");
    }

    private HttpResult post(String url, String body, String contentType) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(HTTP_TIMEOUT_SEC))
                .header("Content-Type", contentType)
                .header("User-Agent", "ojtime-alert/1.0")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new HttpResult(resp.statusCode(), resp.body() == null ? "" : resp.body());
    }

    private static Map<String, Object> channel(String name, boolean ok, String detail) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("ok", ok);
        m.put("detail", detail == null ? "" : (detail.length() > MAX_DETAIL ? detail.substring(0, MAX_DETAIL) : detail));
        return m;
    }

    private static String typeMsg(Exception e) {
        String m = e.getMessage();
        return e.getClass().getSimpleName() + (m == null || m.isBlank() ? "" : ": " + m);
    }

    /** 错误信息脱敏：去掉密钥片段，避免随接口回显给前端。 */
    private static String redact(String msg, String secret) {
        String out = msg == null ? "" : msg;
        if (secret != null) {
            out = out.replace(secret, "****");
            int idx = secret.indexOf("key=");
            if (idx >= 0) {
                String key = secret.substring(idx + 4);
                if (!key.isBlank()) {
                    out = out.replace(key, "****");
                }
            }
        }
        out = out.replaceAll("(?i)(key|token|sendkey)=([A-Za-z0-9_\\-]{6,})", "$1=****");
        return out.length() > MAX_DETAIL ? out.substring(0, MAX_DETAIL) : out;
    }

    private long number(String key, long fallback) {
        String raw = resolve(key);
        long v;
        if (raw == null || raw.isBlank()) {
            v = fallback;
        } else {
            try {
                v = Long.parseLong(raw.trim());
            } catch (NumberFormatException e) {
                v = fallback;
            }
        }
        long[] r = RANGES.get(key);
        if (r != null) {
            v = Math.max(r[0], Math.min(r[1], v));
        }
        return v;
    }

    private String resolve(String key) {
        return SettingDefaults.resolve(settingMapper, key);
    }

    private static String trim(String v) {
        return v == null ? "" : v.trim();
    }

    private record HttpResult(int status, String body) {
    }
}
