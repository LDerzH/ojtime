package com.ojtime.web.teachplan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 教学计划（表 teach_plan，155 Slice1）。一份学期大纲模板，站点共享或教师个人。 */
@Data
@TableName("teach_plan")
public class TeachPlan {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;

    /** 适用年级（可空）。 */
    private Long gradeId;

    /** 学期，如「2026-秋」。 */
    private String term;

    private String description;

    /** 创建者（教师/管理员）。 */
    private Long ownerId;

    /** site=站点共享（默认） | teacher=个人。 */
    private String scope;

    private Boolean deleted;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
