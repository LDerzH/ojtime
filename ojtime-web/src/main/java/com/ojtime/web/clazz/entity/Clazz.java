package com.ojtime.web.clazz.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 班级。字段与 03-数据库设计.sql 对齐，并按阶段 8 需求扩展：
 * description（简介）、deleted（软删除）、updated_at（编辑时间）。
 */
@Data
@TableName("clazz")
public class Clazz {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    /** 创建者（教师） */
    private Long ownerId;

    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Long aiTeacherId;

    /** 所属年级 id（阶段49；引用 grade，可空）。班级升级为「教学班」。 */
    private Long gradeId;

    /** 校区 id（多校区改造 P1）：年级 / 教学班 / 用户的最外层归属 */
    private Long campusId;

    private String description;

    private Boolean deleted;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
