package com.ojtime.web.sensitive.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 敏感词（阶段「敏感词过滤 + 自动禁言」）。
 *
 * <p>字段与 {@code schema-sensitive-word.sql} 的 {@code sensitive_word} 表一致。</p>
 *
 * @see com.ojtime.web.sensitive.SensitiveWordService
 */
@Data
@TableName("sensitive_word")
public class SensitiveWord {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 词条原文（展示用；匹配前会做归一化） */
    private String word;

    /**
     * 级别（默认 2）：
     * <ul>
     *   <li>1 = 提示档：不拦截、不处罚，仅记录命中日志</li>
     *   <li>2 = 拦截档：拦截发送（400 不落库）；累计达阈值触发禁言；action=replace 时替换为 *** 放行</li>
     *   <li>3 = 硬拦档：拦截发送；<b>首次即禁言</b>（跳过阈值），时长按策略（可为永久）</li>
     * </ul>
     */
    private Integer level;

    /** 是否启用 */
    private Boolean enabled;

    /** 分类（政治敏感/违法违规/辱骂攻击/广告引流/色情；可空） */
    private String category;

    /** 备注（可空） */
    private String remark;

    /** 创建人 users.id（可空） */
    private Long createdBy;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
