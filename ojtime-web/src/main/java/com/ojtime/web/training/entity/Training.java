package com.ojtime.web.training.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 训练题单。字段与 03-数据库设计.sql 的 training 对齐，并按阶段 8 需求扩展：
 * is_public（可见范围：全体/班级）、clazz_id（下发班级）、
 * deleted（软删除）、updated_at（编辑时间）。
 */
@Data
@TableName("training")
public class Training {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;

    private String description;

    private Long ownerId;

    /** 校区 id（多校区改造 P3b）：创建人所属校区 */
    private Long campusId;

    /** true=全体可见 / false=非全体（下发班级或仅自己） */
    private Boolean isPublic;

    /** 下发班级（visibility=clazz 时生效） */
    private Long clazzId;

    /**
     * 可见范围三档（语义唯一）：
     * <ul>
     *   <li>{@code public}  —— 全体可见（is_public=true, clazz_id=null）</li>
     *   <li>{@code clazz}   —— 下发班级可见（is_public=false, clazz_id=某班）</li>
     *   <li>{@code private} —— 仅创建者本人可见（is_public=false, clazz_id=null）</li>
     * </ul>
     * is_public / clazz_id 与之保持同步，仅为兼容历史查询保留。
     */
    private String visibility;

    private Boolean deleted;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
