package com.ojtime.web.plan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 知识点前置关系（有向边：{@link #kpId} 依赖 {@link #prereqKpId}）。 */
@Data
@TableName("kp_prereq")
public class KpPrereq {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 下游知识点 id。 */
    private Long kpId;

    /** 前置知识点 id。 */
    private Long prereqKpId;

    private OffsetDateTime createdAt;
}
