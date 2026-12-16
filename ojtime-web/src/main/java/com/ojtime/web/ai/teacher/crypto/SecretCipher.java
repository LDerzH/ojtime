package com.ojtime.web.ai.teacher.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 敏感串对称加密（AES-256-GCM）—— 用于 {@code teacher_ai_config.api_key_enc}。
 *
 * <p><b>密钥来源</b>（按优先级）：环境变量 {@code OJTIME_AI_CRYPTO_SECRET}
 * → 环境变量 {@code OJTIME_JWT_SECRET}（生产已由 systemd.env 注入）
 * → 固定兜底常量（仅开发；启动期 warn）。密钥材料经 SHA-256 派生为 32 字节 AES 密钥。</p>
 *
 * <p><b>安全纪律</b>：只加密/解密，绝不打印明文或密钥；密文格式 {@code base64(iv(12) || ciphertext+tag)}。
 * 每次加密随机 IV；GCM tag 128 位。密钥变更会导致旧密文不可解（调用方需容错为空）。</p>
 */
@Component
public class SecretCipher {

    private static final Logger log = LoggerFactory.getLogger(SecretCipher.class);

    /** 开发兜底（生产必须由环境变量注入真实密钥）。 */
    private static final String DEV_FALLBACK = "ojtime-dev-only-ai-crypto-key-do-not-use-in-prod";

    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public SecretCipher() {
        this.key = new SecretKeySpec(deriveKey(), "AES");
    }

    private static byte[] deriveKey() {
        String material = System.getenv("OJTIME_AI_CRYPTO_SECRET");
        if (material == null || material.isBlank()) {
            material = System.getenv("OJTIME_JWT_SECRET");
        }
        if (material == null || material.isBlank()) {
            material = DEV_FALLBACK;
            log.warn("未检测到 OJTIME_AI_CRYPTO_SECRET / OJTIME_JWT_SECRET，AI 密钥加密回退到开发兜底密钥（生产请务必配置）");
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(material.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("派生加密密钥失败");
        }
    }

    /** 加密：返回 base64(iv||ct)。明文为空 → 返回空串。 */
    public String encrypt(String plain) {
        if (plain == null || plain.isEmpty()) {
            return "";
        }
        try {
            byte[] iv = new byte[IV_LEN];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ct, 0, out, iv.length, ct.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            throw new IllegalStateException("加密失败");
        }
    }

    /** 解密：失败/密钥变更/空 → 返回 null（调用方容错，绝不明文兜底、绝不抛栈到外部）。 */
    public String decrypt(String enc) {
        if (enc == null || enc.isBlank()) {
            return null;
        }
        try {
            byte[] all = Base64.getDecoder().decode(enc);
            if (all.length <= IV_LEN) {
                return null;
            }
            byte[] iv = new byte[IV_LEN];
            System.arraycopy(all, 0, iv, 0, IV_LEN);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] pt = c.doFinal(all, IV_LEN, all.length - IV_LEN);
            return new String(pt, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("AI 密钥解密失败（密钥可能已变更），按未配置处理");
            return null;
        }
    }

    /** 掩码（首 3 + **** + 末 4；太短整体 ****）。与 SettingDefaults.mask 口径一致。 */
    public static String mask(String v) {
        if (v == null || v.isBlank()) {
            return "";
        }
        String s = v.trim();
        if (s.length() <= 4) {
            return "****";
        }
        String head = s.length() >= 7 ? s.substring(0, 3) : "";
        return head + "****" + s.substring(s.length() - 4);
    }

    /** 是否为掩码/空（保存时表示「保留原值」）。 */
    public static boolean isMaskedOrBlank(String v) {
        return v == null || v.isBlank() || v.contains("****");
    }
}
