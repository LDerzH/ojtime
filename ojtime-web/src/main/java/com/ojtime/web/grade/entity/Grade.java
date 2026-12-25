package com.ojtime.web.grade.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 年级字典（阶段49）。字段与 {@code schema-stage49-realname.sql} 保持一致。
 *
 * <p>实名认证与教学班（clazz）的年级下拉都读它。可管理（名称 / 排序 / 启用）。</p>
 */
@Data
@TableName("grade")
public class Grade {

    @TableId(type = IdType.AUTO)
    private Long id;


    /** 校区 id（多校区改造 P1）：年级 / 教学班 / 用户的最外层归属 */
    private Long campusId;
    /** 年级名（唯一，如「初一」「高一」「2026级」） */
    private String name;

    /** 展示排序，越小越靠前 */
    private Integer sort;

    /** 是否启用（停用后不出现在下拉，但存量引用仍保留） */
    private Boolean enabled;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
