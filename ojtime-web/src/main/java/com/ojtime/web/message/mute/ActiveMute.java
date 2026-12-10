package com.ojtime.web.message.mute;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Set;

/**
 * 当前生效的禁言（内存视图，供 {@link MuteGuard} 判定与文案拼装）。
 *
 * @param id        user_mute.id
 * @param userId    被禁言用户 users.id
 * @param scope     生效范围集合
 * @param reason    原因（可空）
 * @param mutedAt   禁言时间
 * @param expiresAt 到期时间；{@code null}=永久
 */
public record ActiveMute(Long id, Long userId, Set<String> scope, String reason,
                         OffsetDateTime mutedAt, OffsetDateTime expiresAt) {

    /** 是否命中某范围。 */
    public boolean covers(String scope) {
        return scope != null && this.scope != null && this.scope.contains(scope);
    }

    /** 是否永久禁言。 */
    public boolean permanent() {
        return expiresAt == null;
    }

    /** 剩余时长；永久返回 {@code null}；已过期返回负值（调用方自行判断）。 */
    public Duration remaining() {
        return expiresAt == null ? null : Duration.between(OffsetDateTime.now(), expiresAt);
    }
}
