package com.ojtime.web.message.mute;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 禁言闸门（阶段99）：在写操作入口调用 {@link #check(Long, String)}，
 * 命中禁言则抛 {@link AccessDeniedException}（映射 403），文案含原因 + 剩余时间。
 *
 * <p>实现为 Spring 组件，但对外暴露<b>静态</b> {@link #check}，由构造器把
 * {@link MuteService} 注入到静态字段 —— 这样挂接点只需一行静态调用，
 * 无需改动各 Service 的构造器签名。</p>
 *
 * <p>注意：在非 Spring 上下文（如未装配的单测）中静态引用为 null 时，
 * {@link #check} 直接放行（不影响既有单测）。</p>
 */
@Component
public class MuteGuard {

    private static MuteService muteService;

    public MuteGuard(MuteService muteService) {
        MuteGuard.muteService = muteService;
    }

    /**
     * 校验用户在指定范围是否被禁言；命中则抛 403。
     *
     * @param uid   用户 users.id（当前操作者）
     * @param scope 范围（见 {@link MuteScope}）
     */
    public static void check(Long uid, String scope) {
        MuteService svc = muteService;
        if (svc == null || uid == null || scope == null) {
            return;
        }
        svc.blockingMute(uid, scope).ifPresent(m -> {
            throw new AccessDeniedException(buildMessage(m));
        });
    }

    /** 拼装「原因 + 剩余时间」文案。 */
    static String buildMessage(ActiveMute m) {
        String reason = (m.reason() == null || m.reason().isBlank()) ? "未记录具体原因" : m.reason();
        if (m.permanent()) {
            return "您已被永久禁言（原因：" + reason + "）";
        }
        return "您已被禁言（原因：" + reason + "），剩余 " + humanize(m.remaining());
    }

    /** 时长人性化：X 天 Y 小时 / Y 小时 Z 分 / Z 分。 */
    static String humanize(Duration d) {
        if (d == null) {
            return "永久";
        }
        long sec = d.getSeconds();
        if (sec <= 0) {
            return "0 分";
        }
        long days = sec / 86400;
        long hours = (sec % 86400) / 3600;
        long mins = (sec % 3600) / 60;
        if (days > 0) {
            return days + " 天 " + hours + " 小时";
        }
        if (hours > 0) {
            return hours + " 小时 " + mins + " 分";
        }
        return Math.max(1, mins) + " 分";
    }
}
