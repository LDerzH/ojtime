package com.ojtime.web.setting;

import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.springframework.stereotype.Service;

import java.util.Set;

/**
 * 邮件 / SMTP 配置（自 {@link SystemSettingService} 抽出）：{@code mail.*} 读取 +
 * 敏感项（{@code mail.password}）的掩码口径。
 *
 * <p><b>敏感项</b>：{@code mail.password} 属私有配置，不出现在公开 GET；
 * 管理接口回显时只给掩码；保存时空 / 仅掩码 = 保留原值。真实值只经
 * {@link #password()} 供内部发信使用，绝不落日志/响应。</p>
 *
 * <p>本服务只读写 {@code mail.*} 相关键；通用键值读写仍由门面 {@link SystemSettingService}
 * 负责。对外方法签名与抽出前 {@code SystemSettingService} 内的同名逻辑保持一致。</p>
 */
@Service
public class MailSettings {

    /**
     * 需掩码回显的敏感键（管理端读取时只给掩码；保存时空/仅掩码 = 保留原值）。
     */
    public static final Set<String> MASKED_KEYS = Set.of("mail.password");

    private final SystemSettingMapper settingMapper;

    public MailSettings(SystemSettingMapper settingMapper) {
        this.settingMapper = settingMapper;
    }

    /** 该键是否属于需掩码的敏感键。 */
    public boolean isMaskedKey(String key) {
        return MASKED_KEYS.contains(key);
    }

    /** 邮件功能是否开启（默认关闭）。 */
    public boolean isEnabled() {
        return SettingDefaults.parseBool(SettingDefaults.resolve(settingMapper, "mail.enabled"), false);
    }

    /** SMTP 服务器地址。 */
    public String host() {
        return SettingDefaults.trimToEmpty(SettingDefaults.resolve(settingMapper, "mail.host"));
    }

    /** SMTP 端口（非法值回退 465）。 */
    public int port() {
        String v = SettingDefaults.resolve(settingMapper, "mail.port");
        if (v == null || v.isBlank()) {
            return 465;
        }
        try {
            int p = Integer.parseInt(v.trim());
            return (p > 0 && p <= 65535) ? p : 465;
        } catch (NumberFormatException e) {
            return 465;
        }
    }

    /** SMTP 用户名（通常即发件邮箱）。 */
    public String username() {
        return SettingDefaults.trimToEmpty(SettingDefaults.resolve(settingMapper, "mail.username"));
    }

    /** SMTP 授权码/密码（<b>敏感</b>，仅供发信内部使用，绝不落日志/响应）。 */
    public String password() {
        return SettingDefaults.trimToEmpty(SettingDefaults.resolve(settingMapper, "mail.password"));
    }

    /** 发件地址（为空时回退为 username）。 */
    public String from() {
        String f = SettingDefaults.trimToEmpty(SettingDefaults.resolve(settingMapper, "mail.from"));
        return f.isEmpty() ? username() : f;
    }

    /** 发件人显示名（默认「OJTime 在线评测」）。 */
    public String fromName() {
        String v = SettingDefaults.trimToEmpty(SettingDefaults.resolve(settingMapper, "mail.fromName"));
        return v.isEmpty() ? SettingDefaults.DEFAULTS.get("mail.fromName") : v;
    }

    /** 是否使用 SSL（465 直连 SSL；false 且端口 587 走 STARTTLS）。 */
    public boolean ssl() {
        return SettingDefaults.parseBool(SettingDefaults.resolve(settingMapper, "mail.ssl"), true);
    }
}
