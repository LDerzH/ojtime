package com.ojtime.web.sensitive.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 敏感词豁免词（白名单）（阶段「敏感词过滤 + 自动禁言」追加）。
 *
 * <p>用途：术语撞库防误杀。内容中出现豁免词的片段不判命中（当前实现为「整体词豁免」：
 * 内容包含任一豁免词时整段跳过过滤）。</p>
 */
@Data
@TableName("sensitive_allow_word")
public class SensitiveAllowWord {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 豁免词原文（匹配前归一化） */
    private String word;

    /** 备注（可空） */
    private String remark;

    /** 创建人 users.id */
    private Long createdBy;

    private OffsetDateTime createdAt;
}
