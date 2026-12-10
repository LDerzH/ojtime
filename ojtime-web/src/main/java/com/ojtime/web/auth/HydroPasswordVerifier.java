package com.ojtime.web.auth;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.spec.InvalidKeySpecException;

/**
 * HydroOJ 密码哈希校验器。
 *
 * <p>HydroOJ 的 hashType="hydro" 密码哈希算法为标准 PBKDF2：</p>
 * <pre>
 *   PBKDF2WithHmacSHA256(password, salt, iterations=100000, keyLength=64字节)
 *   取 hex 前 64 字符
 * </pre>
 *
 * <p>其中 salt 是 32 长度的字母数字字符串（字典 a-zA-Z0-9），
 * 作为 UTF-8 字符串传入 pbkdf2（与 Node.js {@code crypto.pbkdf2} 对字符串 salt 的
 * 处理一致）。存储时用户集合字段为 {@code salt}(32字符) + {@code hash}(64 hex字符)。</p>
 *
 * <p>本类只做纯校验，不依赖 Spring 容器，方便迁移脚本/测试独立使用。</p>
 */
public final class HydroPasswordVerifier {

    private static final int ITERATIONS = 100000;
    private static final int KEY_LENGTH_BYTES = 64;
    private static final int HEX_LENGTH = 64; // 存储的 hash 长度：hex 前 64 字符

    private HydroPasswordVerifier() {
    }

    /**
     * 校验密码是否与 Hydro PBKDF2 哈希匹配。
     *
     * @param password 明文密码
     * @param salt     Hydro 存储的 salt（32 长度字母数字字符串）
     * @param hash     Hydro 存储的 hash（64 hex 字符）
     * @return 匹配返回 true；任一参数为空或长度不合法返回 false
     */
    public static boolean verify(String password, String salt, String hash) {
        if (password == null || salt == null || hash == null) {
            return false;
        }
        if (hash.length() != HEX_LENGTH) {
            return false;
        }
        byte[] key = pbkdf2(password, salt);
        String computedHex = toHex(key).substring(0, HEX_LENGTH);
        return constantTimeEquals(computedHex, hash);
    }

    private static byte[] pbkdf2(String password, String salt) {
        PBEKeySpec spec = new PBEKeySpec(
                password.toCharArray(),
                salt.getBytes(StandardCharsets.UTF_8),
                ITERATIONS,
                KEY_LENGTH_BYTES * 8);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 不可用", e);
        } finally {
            spec.clearPassword();
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8));
    }
}
