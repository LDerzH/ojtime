package com.ojtime.web.auth.emailchange;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 邮箱换绑验证令牌（151）。
 *
 * <p>对应表 {@code email_change_token}。<b>库中只存明文 token 的 SHA-256</b>
 * （{@code tokenHash}），不存明文；明文仅出现在发往「新邮箱」的验证邮件链接里。</p>
 *
 * <p>与 {@code password_reset_token}（阶段37）同一套安全模型：一次性 + 30 分钟过期 +
 * 只存哈希 + 记录请求 IP。区别：本表额外保存目标新邮箱 {@code newEmail}，
 * 用户点击链接时以该值覆盖 {@code users.email}。</p>
 */
@Data
@TableName("email_change_token")
public class EmailChangeToken {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 归属用户 users.id */
    private Long userId;

    /** 目标新邮箱（已 trim + 小写） */
    private String newEmail;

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
