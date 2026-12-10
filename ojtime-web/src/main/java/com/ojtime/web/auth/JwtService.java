package com.ojtime.web.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 签发 / 解析服务（jjwt 0.12.x，HS256，无状态）。
 *
 * <p>密钥来源：环境变量 {@code OJTIME_JWT_SECRET}（由启动脚本生成 jwt.env 提供）。</p>
 *
 * <p><b>DEV-ONLY 回退</b>：仅当环境变量缺失时（例如本地 IDE 直接启动）才使用下面的
 * 固定常量，并打印警告。该常量只是开发兜底，<b>绝不能用于生产</b>；生产必须注入真实随机密钥。</p>
 */
@Component
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);

    /** DEV-ONLY 回退密钥（>= 32 字节），仅开发兜底，生产禁止使用 */
    private static final String DEV_ONLY_SECRET =
            "ojtime-dev-only-jwt-secret-do-not-use-in-production-0123456789";

    private final SecretKey key;
    private final long expirationMs;

    public JwtService(@Value("${ojtime.jwt.secret:}") String secret,
                      @Value("${ojtime.jwt.expiration-days:7}") long expirationDays) {
        if (secret == null || secret.isBlank()) {
            log.warn("未配置 OJTIME_JWT_SECRET，使用 DEV-ONLY 回退密钥（仅限开发，生产必须注入真实密钥）");
            secret = DEV_ONLY_SECRET;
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
     * 签发<b>短期</b> access token（172b：AI 造题「以提出者身份建题」场景）。
     *
     * <p>除<b>过期时间</b>外，其余 claims 与 {@link #generate(CurrentUser)} 完全一致
     * （subject=userId、username、status）。用途：把 token 随 hook 消息传给造题 agent，
     * 让 agent 以「提出需求的老师」身份调用建题/上传接口，从而题目 owner = 该老师。</p>
     *
     * <p>短时效（默认 30 分钟）用于降低泄露风险；该 token <b>不落库、不写日志</b>。</p>
     *
     * @param user    提出需求的用户（id/username/status 写入 claims）
     * @param minutes 有效期（分钟）；小于等于 0 时回退到 30 分钟
     * @return JWT 字符串
     */
    public String generateShortLived(CurrentUser user, long minutes) {
        long effectiveMinutes = minutes > 0 ? minutes : 30L;
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(user.id()))
                .claim("username", user.username())
                .claim("status", user.status())
                .issuedAt(now)
                .expiration(new Date(now.getTime() + effectiveMinutes * 60_000L))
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
