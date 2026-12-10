package com.ojtime.web.sensitive.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 敏感词命中日志（阶段「敏感词过滤 + 自动禁言」）。
 *
 * <p>一条命中记录 = 一次「某用户发布的内容命中某个词」。仅记录，不存全文
 * （{@link #contentExcerpt} 为截断摘要，避免日志膨胀 / 二次泄露）。</p>
 *
 * <p>字段与 {@code schema-sensitive-word.sql} 的 {@code sensitive_hit_log} 表一致。</p>
 */
@Data
@TableName("sensitive_hit_log")
public class SensitiveHitLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 命中用户 users.id（可空：理论上必有，匿名场景兜底） */
    private Long userId;

    /** 命中的词（原文，便于人读） */
    private String word;

    /** 命中词的级别：1=提示 2=拦截 3=硬拦 */
    private Integer level;

    /** 发布场景：post / solution / pm / announcement / file / report 等 */
    private String scope;

    /** 内容摘要（截断，≤200 字符） */
    private String contentExcerpt;

    /** 处理动作：block=拦截 replace=替换放行 hint=仅提示 */
    private String action;

    /** 命中来源：text=正文 / image=图片 OCR（默认 text） */
    private String source;

    /** 若触发自动禁言，对应 user_mute.id；否则 null */
    private Long muteId;

    private java.time.OffsetDateTime createdAt;
}
