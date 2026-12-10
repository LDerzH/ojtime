package com.ojtime.web.auth.passwordreset;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 密码重置令牌（阶段37）。
 *
 * <p>对应表 {@code password_reset_token}。<b>库中只存明文 token 的 SHA-256</b>
 * （{@code tokenHash}），不存明文；明文仅出现在发给用户的邮件链接里。</p>
 */
@Data
@TableName("password_reset_token")
public class PasswordResetToken {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 归属用户 users.id */
    private Long userId;

    /** 明文 token 的 SHA-256（hex，64 字符） */
    private String tokenHash;

    /** 过期时间（签发时 = now + 30 分钟） */
    private OffsetDateTime expiresAt;

    /** 是否已使用 */
    private Boolean used;

    /** 签发时间 */
    private OffsetDateTime createdAt;

    /** 请求来源 IP（可选） */
    private String requestIp;
}
