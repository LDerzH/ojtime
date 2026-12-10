package com.ojtime.web.clazz.entity;

import com.baomidou.mybatisplus.annotation.IdType;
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

    /** 所属年级 id（阶段49；引用 grade，可空）。班级升级为「教学班」。 */
    private Long gradeId;

    private String description;

    private Boolean deleted;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
