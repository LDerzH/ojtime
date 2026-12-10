package com.ojtime.web.plan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 学习规划·知识点（独立于 tag 表的精编清单）。 */
@Data
@TableName("kp")
public class Kp {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 知识点名称（唯一）。 */
    private String name;

    /** 排序号，小在前。 */
    private Integer sortOrder;

    /** 软删。 */
    private Boolean deleted;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
