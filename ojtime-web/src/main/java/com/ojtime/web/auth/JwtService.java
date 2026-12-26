package com.ojtime.web.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 签发 / 解析服务（jjwt 0.12.x，HS256，无状态）。
 *
 * <p>密钥来源：环境变量 {@code OJTIME_JWT_SECRET}（由 EnvironmentFile 注入）。
 * 未配置或长度不足时启动直接失败，不再提供开发回退密钥。</p>
 */
@Component
public class JwtService {

    private final SecretKey key;
    private final long expirationMs;

    public JwtService(@Value("${ojtime.jwt.secret:}") String secret,
                      @Value("${ojtime.jwt.expiration-days:7}") long expirationDays) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("必须配置 OJTIME_JWT_SECRET（>= 32 字节）");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("OJTIME_JWT_SECRET 长度必须 >= 32 字节（HS256 要求）");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationDays * 24L * 3600L * 1000L;
    }

    /**
     * 签发 access token。
     *
     * <p><b>阶段48</b>：不再写入 {@code permission} 档位 claim —— 权限完全由
     * 服务端按 userId 实时解析角色权限点（{@code RolePermissionResolver}），
     * 不依赖 token 内的档位快照。</p>
     *
     * @param user 当前用户（id/username/status 写入 claims；permission 字段已忽略）
     * @return JWT 字符串
     */
    public String generate(CurrentUser user) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(user.id()))
                .claim("username", user.username())
                .claim("status", user.status())
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expirationMs))
                .signWith(key)
                .compact();
    }

    /**
     * 解析并校验 token。
     *
     * @param token JWT 字符串
     * @return Claims（签名/过期非法会抛 JwtException 子类）
     */
    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
