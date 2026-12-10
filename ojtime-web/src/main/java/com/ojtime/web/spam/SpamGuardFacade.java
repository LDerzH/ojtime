package com.ojtime.web.spam;

import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.message.mute.MuteService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Set;

/**
 * 刷屏拦截入口（与 {@code SensitiveGuard} 同款静态闸门模式）。
 *
 * <p>发布点只需一行静态调用 {@link #check}；命中抛 400，前端提示「发送过于频繁」。</p>
 *
 * <p>命中后累计违规次数，达阈值自动禁言该场景一段时间（时长后台可配）。</p>
 *
 * <p><b>不判断内容语义</b>：只看「同人 + 同对象 + 窗口内条数 + 重复占比」，
 * 因此不会出现文字狱式误判。脏话等语义判定仍由敏感词库负责。</p>
 */
@Component
public class SpamGuardFacade {

    private static final Logger log = LoggerFactory.getLogger(SpamGuardFacade.class);

    private static SpamGuard spamGuard;
    private static MuteService muteService;

    public SpamGuardFacade(SpamGuard spamGuard, MuteService muteService) {
        SpamGuardFacade.spamGuard = spamGuard;
        SpamGuardFacade.muteService = muteService;
    }

    /**
     * 刷屏检查。命中抛 {@link IllegalArgumentException}（400）。
     *
     * @param uid   发送者
     * @param scope 禁言场景（PM / POST / SOLUTION）
     * @param key   接收对象标识（私信=对端 uid；帖子=帖子 id）
     * @param text  内容（仅算重复率，不做语义判断）
     */
    public static void check(Long uid, String scope, String key, String text) {
        SpamGuard g = spamGuard;
        if (g == null || uid == null) {
            return;
        }
        try {
            // 教师/管理员豁免
            if (g.exemptStaff() && isStaff()) {
                return;
            }
            String target = (key == null || key.isBlank()) ? "0" : key;
            SpamGuard.Verdict v = g.check(uid, scope, target, text);
            if (v == null) {
                return;
            }
            log.info("刷屏命中: uid={} scope={} target={} count={} dup={}%",
                    uid, scope, target, v.count(), v.duplicateRatio());

            // 累计违规 → 可能禁言
            int muteSeconds = g.recordViolationAndMaybeMute(uid, scope, target);
            if (muteSeconds > 0) {
                applyMute(uid, scope, muteSeconds);
            }
            throw new IllegalArgumentException("发送过于频繁，请稍后再试");
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            // fail-open：检测异常不阻断正常发送
            log.warn("刷屏检查异常（fail-open）: {}", e.toString());
        }
    }

    /** 实际执行禁言。 */
    private static void applyMute(long uid, String scope, int seconds) {
        MuteService ms = muteService;
        if (ms == null) {
            return;
        }
        try {
            ms.applyBySystem(uid, Set.of(scope), Duration.ofSeconds(seconds),
                    "刷屏自动禁言（短时间内重复发送）");
            log.info("刷屏自动禁言: uid={} scope={} {}秒", uid, scope, seconds);
        } catch (Exception e) {
            log.warn("刷屏自动禁言失败: {}", e.toString());
        }
    }

    /** 当前用户是否教师/管理员（豁免刷屏判断）。 */
    private static boolean isStaff() {
        try {
            return PermissionService.has(PermKeys.IDENTITY_TEACHER)
                    || PermissionService.has(PermKeys.IDENTITY_ADMIN);
        } catch (Exception e) {
            return false;
        }
    }
}
