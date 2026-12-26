package com.ojtime.web.campus.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 校区（多校区改造 P1，2026-12-25）。
 *
 * <p>层级：校区 → 年级 → 教学班。教师严格属于一个校区，学生经实名/导入确定校区。</p>
 */
@Data
@TableName("campus")
public class Campus {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 校区名（唯一，如「河间校区」） */
    private String name;

    /** 简短代号（可空，用于展示/导入） */
    private String code;

    /** 展示排序，越小越靠前 */
    private Integer sort;

    /** 是否启用（停用后不出现在下拉，存量引用保留） */
    private Boolean enabled;

    /** OIerDb 获奖数据匹配校名（换行分隔，可配置多个曾用名/全称） */
    @TableField("oier_schools")
    private String oierSchools;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
