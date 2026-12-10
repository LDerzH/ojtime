package com.ojtime.web.limit;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.RolePermissions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 内容字数限制静态闸门（阶段143「内容字数限制」）。
 *
 * <p>与 {@code MuteGuard} / {@code SensitiveGuard} 同款：实现为 Spring 组件，但对外暴露
 * <b>静态</b> {@link #check(String, String)}，由构造器把 {@link LimitSettings} 注入静态字段——
 * 这样各发布点只需一行静态调用，无需改动各 Service 的构造器签名。</p>
 *
 * <p>语义：超限抛 {@link IllegalArgumentException}（全局异常映射 400），文案含上限。</p>
 *
 * <p><b>fail-open</b>：非 Spring 上下文（静态引用为 null）直接放行；{@link LimitSettings}
 * 读取内部异常一律回退内置默认值；未知配置键不限制——绝不因限流器自身错误阻断正常发布。</p>
 */
@Component
public class ContentLimitService {

    private static final Logger log = LoggerFactory.getLogger(ContentLimitService.class);

    private static LimitSettings settings;

    public ContentLimitService(LimitSettings settings) {
        ContentLimitService.settings = settings;
    }

    /**
     * 校验文本是否超出该场景字数上限；超限抛 400。
     *
     * @param key  场景键（见 {@link LimitSettings} 常量）
     * @param text 待检文本（null / 空字符串直接放行）
     */
    public static void check(String key, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        LimitSettings s = settings;
        if (s == null) {
            // 未装配（如未接 Spring 的单测）→ 放行，与 MuteGuard / SensitiveGuard 一致
            return;
        }
        int max;
        boolean exempt;
        try {
            max = s.limit(key);
            exempt = s.exemptStaff();
        } catch (Exception e) {
            // fail-open：限流器内部错误不阻断发布
            log.warn("字数限制读取失败，已放行 key={} err={}", key, e.toString());
            return;
        }
        if (max <= 0) {
            // 未知键 / 无效配置 → 不限制
            return;
        }
        if (exempt && isStaff()) {
            return;
        }
        if (text.length() > max) {
            throw new IllegalArgumentException("内容超出字数上限：最多 " + max + " 字");
        }
    }

    /** 当前操作者是否为员工（教师 / 管理员）；任何异常视为非员工。 */
    private static boolean isStaff() {
        try {
            CurrentUser cu = AuthUtils.currentUser();
            return cu != null && RolePermissions.isStaff(cu.permissions());
        } catch (Exception e) {
            return false;
        }
    }

    /** 供单测注入（package-private）。 */
    static void setSettingsForTest(LimitSettings s) {
        settings = s;
    }
}
